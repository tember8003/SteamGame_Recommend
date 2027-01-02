import "@testing-library/jest-dom/vitest";
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import MetricsPage from './page';
import { fetchDashboard, fetchStatus, fetchExplorer, DashboardAuthError } from './api';
import type { Dashboard, Ops, Status } from './types';

vi.mock('./api', () => ({
  fetchDashboard: vi.fn(),
  fetchStatus: vi.fn(),
  fetchExplorer: vi.fn(),
  DashboardAuthError: class extends Error {},
}));

const TOKEN_KEY = 'playloom_metrics_token';

const sample: Dashboard = {
  range: '7d', from: '2026-11-02', to: '2026-11-08', timezone: 'Asia/Seoul',
  funnels: {
    taste: [{ step: 'LANDING_VISIT', visitors: 120 }, { step: 'FEATURE_SELECT', visitors: 60 }],
    library: [{ step: 'LANDING_VISIT', visitors: 120 }, { step: 'LIBRARY_COMPLETE', visitors: 30 }],
  },
  trend: [
    { date: '2026-11-07', visitors: 10, testCompletes: 4, libraryCompletes: 1 },
    { date: '2026-11-08', visitors: 5, testCompletes: 2, libraryCompletes: 0 },
  ],
  distribution: {
    features: [{ code: 'TASTE', count: 9 }], tasteTypes: [{ code: 'EMCS', count: 3 }],
    libraryLedger: [], libraryCrime: [], libraryGenre: [], libraryRecordedSince: null,
  },
  recommendations: { totalImpressions: 0, contexts: [], topGames: [] },
  shares: {
    taste: { linkClicks: 4, imageClicks: 0, inflows: 2, inflowPerClick: 0.5 },
    library: { linkClicks: 0, imageClicks: 0, inflows: 0, inflowPerClick: null },
  },
};

const LONG_NOTE = 'pages=141 stop=end-of-results skipped=1 unknownTags=0 extra=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaa';

// 운영 상태 샘플, 서버 상태+이벤트 1건(장부 판정 있음)+오류 없음+수집 상태(경고 없음)
const sampleStatus: Status = {
  server: { revision: 'abcdef1234567890', startedAt: '2026-11-08T05:47:22Z', flywayVersion: '29' },
  recentEvents: [
    { at: '2026-11-08T05:47:22Z', type: 'LIBRARY_COMPLETE', ref: null, channel: null, ledgerCode: 'PRACTICAL', crimeCode: null, genreCode: null },
  ],
  errors: { since: '2026-11-08T05:47:22Z', counts: [], recent: [] },
  collection: {
    jobs: [
      {
        batchType: 'steam_catalog', lastStartedAt: '2026-11-20T05:30:00Z', lastFinishedAt: '2026-11-20T06:00:00Z',
        lastProcessed: 39958, lastFailed: 0, lastNote: LONG_NOTE, lastRunFailed: false, running: false, stuck: false,
        lastSuccessAt: '2026-11-20T06:00:00Z', lastSuccessProcessed: 39958, expectedIntervalHours: 26,
        stale: false, runs7d: 7, failedRuns7d: 0,
      },
      {
        batchType: 'tag_cooccurrence', lastStartedAt: '2026-11-20T06:00:00Z', lastFinishedAt: '2026-11-20T06:01:00Z',
        lastProcessed: 74389, lastFailed: 0, lastNote: 'pairs=74389', lastRunFailed: false, running: false, stuck: false,
        lastSuccessAt: '2026-11-20T06:01:00Z', lastSuccessProcessed: 74389, expectedIntervalHours: 26,
        stale: false, runs7d: 7, failedRuns7d: 0,
      },
      {
        batchType: 'detail_rolling', lastStartedAt: '2026-11-20T12:00:00Z', lastFinishedAt: null,
        lastProcessed: 0, lastFailed: 0, lastNote: null, lastRunFailed: false, running: true, stuck: false,
        lastSuccessAt: '2026-11-20T06:10:00Z', lastSuccessProcessed: 120, expectedIntervalHours: 7,
        stale: false, runs7d: 28, failedRuns7d: 0,
      },
      {
        batchType: 'embed_backfill', lastStartedAt: '2026-11-20T06:15:00Z', lastFinishedAt: '2026-11-20T06:20:00Z',
        lastProcessed: 1000, lastFailed: 0, lastNote: 'processed=1000 failed=0 (api_down)', lastRunFailed: false,
        running: false, stuck: false, lastSuccessAt: '2026-11-20T06:20:00Z', lastSuccessProcessed: 1000, expectedIntervalHours: 26,
        stale: false, runs7d: 7, failedRuns7d: 0,
      },
      // 백엔드가 GNN 학습 주기를 192시간으로 잡으므로 기록이 없으면 주기 초과 경고가 생긴다
      // 경고 없는 샘플로 두려고 주기 안(11-15 일요일)에 성공한 기록을 넣는다
      {
        batchType: 'tag_embedding', lastStartedAt: '2026-11-15T19:00:00Z', lastFinishedAt: '2026-11-15T23:00:00Z',
        lastProcessed: 44356, lastFailed: 0, lastNote: 'games=44356 auc=0.912', lastRunFailed: false, running: false, stuck: false,
        lastSuccessAt: '2026-11-15T23:00:00Z', lastSuccessProcessed: 44356, expectedIntervalHours: 192,
        stale: false, runs7d: 1, failedRuns7d: 0,
      },
    ],
    data: {
      games: 44656, embeddingMissing: 12, tagVectorMissing: 300, textVectorMissing: 42, reviewTextWrites24h: 950,
      lastFunnelEventAt: '2026-11-20T11:00:00Z', lastImpressionAt: null,
    },
    flags: [{ name: 'similarInterleave', enabled: false }],
    warnings: [],
  },
};

beforeEach(() => {
  try { localStorage.clear(); } catch {}
  // 주소의 해시는 테스트 사이에 남으므로 매번 지운다
  window.history.replaceState(null, '', window.location.pathname);
  vi.mocked(fetchDashboard).mockReset();
  vi.mocked(fetchStatus).mockReset();
  vi.mocked(fetchExplorer).mockReset().mockRejectedValue(new Error('offline'));
});

afterEach(() => { cleanup(); });

const chapterNav = () => screen.getByRole('navigation', { name: '대시보드 영역' });
// 메뉴 버튼은 경고 점의 숨은 글자까지 이름에 들어가므로 앞부분으로 찾는다
const chapterButton = (label: string) => within(chapterNav()).getByRole('button', { name: new RegExp(`^${label}`) });
// 메뉴는 서버가 토큰을 받아들인 뒤에 나타나므로 나타날 때까지 기다렸다가 누른다
const goTo = async (label: string) => {
  const nav = await screen.findByRole('navigation', { name: '대시보드 영역' });
  fireEvent.click(within(nav).getByRole('button', { name: new RegExp(`^${label}`) }));
};

describe('MetricsPage', () => {
  // 첫 렌더도 토큰 화면이라 입력칸이 있는지만 보면 확인 중에 갇혀도 통과한다, 입력칸이 풀렸는지까지 본다
  it('asks for a token when none is stored', async () => {
    render(<MetricsPage />);
    // 확인할 토큰이 없는데 토큰을 확인한다고 쓰지 않는다
    expect(screen.getByRole('status')).toHaveTextContent('불러오는 중');
    await waitFor(() => expect(screen.getByLabelText('접근 토큰')).toBeEnabled());
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
  });

  it('loads 7d with the stored token and shows the summary and funnels', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    render(<MetricsPage />);
    expect(await screen.findByTestId('kpi-testCompletes')).toBeInTheDocument();
    expect(fetchDashboard).toHaveBeenCalledWith('secret', '7d');
    // 요약의 테스트 완료는 추이의 합(4 + 2)이다
    expect(screen.getByTestId('kpi-testCompletes')).toHaveTextContent('6');
    expect(screen.getByTestId('kpi-visitors')).toHaveTextContent('120');
    await goTo('방문');
    expect(await screen.findByLabelText('취향 테스트 퍼널')).toBeInTheDocument();
  });

  it('reloads with the chosen range', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    render(<MetricsPage />);
    await screen.findByTestId('kpi-visitors');
    fireEvent.click(screen.getByRole('button', { name: '30일' }));
    await waitFor(() => expect(fetchDashboard).toHaveBeenLastCalledWith('secret', '30d'));
  });

  it('asks again and forgets the token on 401', async () => {
    localStorage.setItem(TOKEN_KEY, 'bad');
    vi.mocked(fetchDashboard).mockRejectedValue(new DashboardAuthError('unauthorized'));
    render(<MetricsPage />);
    expect(await screen.findByText('토큰이 올바르지 않습니다')).toBeInTheDocument();
    const input = screen.getByLabelText('접근 토큰');
    expect(input).toBeEnabled();
    // 확인 중에 잠겼던 입력칸으로 초점을 돌려 바로 다시 입력할 수 있게 한다
    expect(document.activeElement).toBe(input);
    expect(localStorage.getItem(TOKEN_KEY)).toBeNull();
  });

  it('marks library verdicts as not recorded when nothing is recorded yet', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    render(<MetricsPage />);
    await screen.findByTestId('kpi-visitors');
    await goTo('결과');
    expect(await screen.findByText('판정 기록 없음')).toBeInTheDocument();
  });

  it('shows ledger/crime/genre subtitles with Korean verdict names', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    const withVerdicts: Dashboard = {
      ...sample,
      distribution: {
        ...sample.distribution,
        libraryRecordedSince: sample.from,
        libraryLedger: [{ code: 'PRACTICAL', count: 5 }],
        libraryCrime: [{ code: 'GENRE_LOYALIST', count: 3 }],
        libraryGenre: [{ code: 'RPG_ADVENTURE', count: 2 }],
      },
    };
    vi.mocked(fetchDashboard).mockResolvedValue(withVerdicts);
    render(<MetricsPage />);
    await screen.findByTestId('kpi-visitors');
    await goTo('결과');
    expect(await screen.findByText('장부')).toBeInTheDocument();
    expect(screen.getByText('판결문')).toBeInTheDocument();
    expect(screen.getByText('장르')).toBeInTheDocument();
    expect(screen.getByText('실속파')).toBeInTheDocument();
  });

  it('shows an empty-state message when there are no top games', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    render(<MetricsPage />);
    await screen.findByTestId('kpi-visitors');
    await goTo('추천');
    expect(await screen.findByText('아직 노출 데이터가 없습니다')).toBeInTheDocument();
  });

  it('ignores a stale response that arrives after a newer range request', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    let resolveStale!: (value: Dashboard) => void;
    let resolveFresh!: (value: Dashboard) => void;
    const stalePromise = new Promise<Dashboard>(resolve => { resolveStale = resolve; });
    const freshPromise = new Promise<Dashboard>(resolve => { resolveFresh = resolve; });
    vi.mocked(fetchDashboard)
      .mockResolvedValueOnce(sample) // 마운트 때 7일을 처음 조회함
      .mockImplementationOnce(() => stalePromise) // '30일'을 누름
      .mockImplementationOnce(() => freshPromise); // '전체'를 누름

    render(<MetricsPage />);
    await screen.findByTestId('kpi-visitors');

    fireEvent.click(screen.getByRole('button', { name: '30일' }));
    await waitFor(() => expect(fetchDashboard).toHaveBeenCalledTimes(2));
    fireEvent.click(screen.getByRole('button', { name: '전체' }));
    await waitFor(() => expect(fetchDashboard).toHaveBeenCalledTimes(3));

    const staleResponse: Dashboard = {
      ...sample, range: '30d',
      funnels: { ...sample.funnels, taste: [{ step: 'LANDING_VISIT', visitors: 999 }] },
    };
    const freshResponse: Dashboard = {
      ...sample, range: 'all',
      funnels: { ...sample.funnels, taste: [{ step: 'LANDING_VISIT', visitors: 42 }] },
    };

    // 마지막 요청('전체')이 먼저 응답한다
    resolveFresh(freshResponse);
    await waitFor(() => expect(screen.getByTestId('kpi-visitors')).toHaveTextContent('42'));

    // 이전 요청('30일')이 늦게 응답해도 화면은 마지막 요청의 숫자를 유지해야 한다
    // act 로 늦은 응답의 후속 처리가 끝날 때까지 기다린 뒤 확인한다
    await act(async () => { resolveStale(staleResponse); await stalePromise; });
    expect(screen.getByTestId('kpi-visitors')).toHaveTextContent('42');
  });

  it('restores the range button to the range on screen when a later request fails', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard)
      .mockResolvedValueOnce(sample) // 마운트 때 7일을 처음 조회함
      .mockImplementationOnce(() => new Promise<Dashboard>(() => {})) // '30일'은 끝나지 않음
      .mockRejectedValueOnce(new Error('down')); // '전체'는 실패함

    render(<MetricsPage />);
    await screen.findByTestId('kpi-visitors');

    fireEvent.click(screen.getByRole('button', { name: '30일' }));
    await waitFor(() => expect(fetchDashboard).toHaveBeenCalledTimes(2));
    fireEvent.click(screen.getByRole('button', { name: '전체' }));

    // 화면 숫자는 7일 그대로이니 버튼도 30일이 아니라 7일로 돌아와야 한다
    await screen.findByText('지표를 불러오지 못했습니다');
    expect(screen.getByRole('button', { name: '7일' })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: '30일' })).toHaveAttribute('aria-pressed', 'false');
  });

  it('shows the three operations status cards with the short commit and the Flyway version', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await goTo('서버');
    expect(await screen.findByLabelText('서버 상태')).toBeInTheDocument();
    expect(screen.getByLabelText('최근 이벤트')).toBeInTheDocument();
    expect(screen.getByLabelText('최근 오류')).toBeInTheDocument();
    // 커밋은 앞 7자리만 보인다
    expect(screen.getByText('abcdef1')).toBeInTheDocument();
    // 서버 상태 영역으로 범위를 좁힌다, Flyway 버전 '29' 가 다른 영역의 숫자와 헷갈리지 않게 한다
    expect(within(screen.getByLabelText('서버 상태')).getByText('29')).toBeInTheDocument();
  });

  it('shows the verdict code of a recent event as its Korean name', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await goTo('서버');
    expect(await screen.findByText('실속파')).toBeInTheDocument();
  });

  it('shows a no-errors message when there have been no errors since startup', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await goTo('서버');
    expect(await screen.findByText('기동 이후 오류 없음')).toBeInTheDocument();
  });

  it('keeps the dashboard numbers when only the status fetch fails', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockRejectedValue(new Error('status down'));
    render(<MetricsPage />);
    expect(await screen.findByText('운영 상태를 불러오지 못했습니다')).toBeInTheDocument();
    expect(screen.getByTestId('kpi-visitors')).toHaveTextContent('120');
    expect(screen.queryByText('지표를 불러오지 못했습니다')).not.toBeInTheDocument();
  });

  it('goes back to the token screen when the status fetch returns 401', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockRejectedValue(new DashboardAuthError('unauthorized'));
    render(<MetricsPage />);
    expect(await screen.findByText('토큰이 올바르지 않습니다')).toBeInTheDocument();
    expect(screen.getByLabelText('접근 토큰')).toBeEnabled();
    expect(localStorage.getItem(TOKEN_KEY)).toBeNull();
  });

  it('keeps the token screen when a stale dashboard response arrives after a status 401', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    let resolveDashboard!: (value: Dashboard) => void;
    const dashboardPromise = new Promise<Dashboard>(resolve => { resolveDashboard = resolve; });
    vi.mocked(fetchDashboard).mockImplementation(() => dashboardPromise);
    vi.mocked(fetchStatus).mockRejectedValue(new DashboardAuthError('unauthorized'));

    render(<MetricsPage />);
    // 운영 상태 조회가 먼저 401 로 실패해 토큰 화면으로 간다, 첫 화면도 토큰 화면이라 오류 문구로 401 처리 시점을 기다린다
    expect(await screen.findByText('토큰이 올바르지 않습니다')).toBeInTheDocument();

    // 늦게 도착하는 대시보드 응답(성공)이 토큰 화면을 다시 뒤집으면 안 된다
    // act 로 후속 처리(setState)까지 끝날 때까지 기다린 뒤 확인한다
    await act(async () => { resolveDashboard(sample); await dashboardPromise; });

    expect(screen.getByLabelText('접근 토큰')).toBeInTheDocument();
    expect(screen.queryByTestId('kpi-visitors')).not.toBeInTheDocument();
  });

  it('shows timestamps converted to Korean time regardless of the test runner timezone', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    // UTC 2026-11-08T05:47:22Z 는 한국 시간으로 11-08 14:47 이다
    await goTo('서버');
    expect(await screen.findByText('11-08 14:47')).toBeInTheDocument();
  });

  it('shows the collection section with no warnings, Korean job names, data figures and the flag', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await goTo('수집');
    const section = await screen.findByLabelText('수집');
    expect(within(section).getByText('경고 없음')).toBeInTheDocument();

    const jobs = within(section).getByLabelText('배치 작업');
    const catalogRow = within(jobs).getByText('카탈로그 수집').closest('tr')!;
    expect(within(catalogRow).getByText('39,958 / 0')).toBeInTheDocument();
    expect(within(catalogRow).getByText('정상')).toBeInTheDocument();
    // 주 1회 도는 GNN 학습은 5일 전 성공이어도 192시간 주기 안이라 정상이다
    const gnnRow = within(jobs).getByText('GNN 학습').closest('tr')!;
    expect(within(gnnRow).getByText('44,356 / 0')).toBeInTheDocument();
    expect(within(gnnRow).getByText('정상')).toBeInTheDocument();
    const detailRow = within(jobs).getByText('상세 수집').closest('tr')!;
    expect(within(detailRow).getByText('실행 중')).toBeInTheDocument();

    const data = within(section).getByLabelText('실제 데이터');
    expect(within(data).getByText('44,656')).toBeInTheDocument();
    expect(within(data).getByText('GNN 벡터 없는 게임').nextSibling).toHaveTextContent('300');
    expect(within(data).getByText('설명문 벡터 없는 게임').nextSibling).toHaveTextContent('42');
    // 마지막 퍼널 이벤트 UTC 2026-11-20T11:00:00Z 는 한국 시간으로 11-20 20:00 이다
    expect(within(data).getByText('2026-11-20 20:00')).toBeInTheDocument();
    expect(within(data).getByText('마지막 추천 노출').nextSibling).toHaveTextContent('-');

    expect(within(section).getByLabelText('기능 설정')).toHaveTextContent('인터리빙꺼짐');
  });

  it('lists each collection warning in Korean and marks failing jobs', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    const jobs = sampleStatus.collection.jobs.map(j =>
      j.batchType === 'embed_backfill' ? { ...j, stale: true }
        : j.batchType === 'tag_cooccurrence' ? { ...j, lastRunFailed: true }
        // 멈춘 실행은 끝난 시각이 비어 있고, 이전 성공 기록은 그대로 남는다
        : j.batchType === 'tag_embedding'
          ? { ...j, lastStartedAt: '2026-11-18T00:00:00Z', lastFinishedAt: null, lastProcessed: 0, lastFailed: 0, lastNote: null, stuck: true }
        : j);
    vi.mocked(fetchStatus).mockResolvedValue({
      ...sampleStatus,
      collection: {
        ...sampleStatus.collection,
        jobs,
        warnings: [
          { code: 'JOB_STUCK', batchType: 'tag_embedding' },
          { code: 'JOB_FAILED', batchType: 'tag_cooccurrence' },
          { code: 'JOB_STALE', batchType: 'embed_backfill' },
          { code: 'CATALOG_DROP', batchType: 'steam_catalog' },
          { code: 'DETAIL_NO_WRITES', batchType: 'detail_rolling' },
        ],
      },
    });
    render(<MetricsPage />);
    await goTo('수집');
    const warnings = await screen.findByLabelText('수집 경고');
    expect(within(warnings).getByText('GNN 학습 24시간 넘게 끝나지 않음 (멈춤 추정)')).toBeInTheDocument();
    expect(within(warnings).getByText('태그 쌍 마지막 실행 실패')).toBeInTheDocument();
    expect(within(warnings).getByText('임베딩 주기 초과')).toBeInTheDocument();
    expect(within(warnings).getByText('카탈로그 저장 수 5% 넘게 감소')).toBeInTheDocument();
    expect(within(warnings).getByText('상세 수집이 돌았는데 24시간 동안 저장된 리뷰 본문 0')).toBeInTheDocument();
    expect(within(warnings).queryByText('경고 없음')).not.toBeInTheDocument();

    const table = screen.getByLabelText('배치 작업');
    expect(within(within(table).getByText('태그 쌍').closest('tr')!).getByText('실패')).toBeInTheDocument();
    expect(within(within(table).getByText('임베딩').closest('tr')!).getByText('주기 초과')).toBeInTheDocument();
    expect(within(within(table).getByText('GNN 학습').closest('tr')!).getByText('멈춤 추정')).toBeInTheDocument();
  });

  it('cuts a long job note and keeps the full note in the title', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await goTo('수집');
    const table = await screen.findByLabelText('배치 작업');
    const row = within(table).getByText('카탈로그 수집').closest('tr')!;
    const note = within(row).getByTitle(LONG_NOTE);
    expect(note.textContent!.length).toBeLessThan(LONG_NOTE.length);
    expect(note.textContent!.endsWith('…')).toBe(true);
  });

  it('shows the interleaving flag as on when it is enabled', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue({
      ...sampleStatus,
      collection: { ...sampleStatus.collection, flags: [{ name: 'similarInterleave', enabled: true }] },
    });
    render(<MetricsPage />);
    await goTo('수집');
    expect(await screen.findByLabelText('기능 설정')).toHaveTextContent('인터리빙켜짐');
  });

  it('shows a never-run weekly job as no record while warning that it is overdue', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    // 백엔드는 주기가 있는 작업이 한 번도 성공하지 못했으면 주기 초과로 본다
    const jobs = sampleStatus.collection.jobs.map(j => (j.batchType !== 'tag_embedding' ? j : {
      ...j, lastStartedAt: null, lastFinishedAt: null, lastProcessed: null, lastFailed: null, lastNote: null,
      lastSuccessAt: null, lastSuccessProcessed: null, stale: true, runs7d: 0,
    }));
    vi.mocked(fetchStatus).mockResolvedValue({
      ...sampleStatus,
      collection: { ...sampleStatus.collection, jobs, warnings: [{ code: 'JOB_STALE', batchType: 'tag_embedding' }] },
    });
    render(<MetricsPage />);
    await goTo('수집');
    const warnings = await screen.findByLabelText('수집 경고');
    expect(within(warnings).getByText('GNN 학습 주기 초과')).toBeInTheDocument();
    const gnnRow = within(screen.getByLabelText('배치 작업')).getByText('GNN 학습').closest('tr')!;
    expect(within(gnnRow).getByText('기록 없음')).toBeInTheDocument();
  });

  // 예전 백엔드 응답에 textVectorMissing 이 없어도 0 으로 보여 주며 깨지지 않는다
  it('defaults missing textVectorMissing to 0 for older backend responses', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    const legacyData = { ...sampleStatus.collection.data };
    delete legacyData.textVectorMissing;
    vi.mocked(fetchStatus).mockResolvedValue({
      ...sampleStatus,
      collection: { ...sampleStatus.collection, data: legacyData },
    });
    render(<MetricsPage />);
    await goTo('수집');
    const data = await screen.findByLabelText('실제 데이터');
    expect(within(data).getByText('설명문 벡터 없는 게임').nextSibling).toHaveTextContent('0');
  });
});

// 경고 2건, 기동 이후 오류 8회(그중 5xx 3회)인 운영 상태, 경고에 맞춰 작업 상태도 바꿔 둔다
const statusWithIssues: Status = {
  ...sampleStatus,
  errors: {
    ...sampleStatus.errors,
    counts: [
      { status: 500, errorCode: 'INTERNAL_ERROR', count: 3 },
      { status: 404, errorCode: 'NOT_FOUND', count: 5 },
    ],
  },
  collection: {
    ...sampleStatus.collection,
    jobs: sampleStatus.collection.jobs.map(j =>
      j.batchType === 'embed_backfill' ? { ...j, stale: true }
        : j.batchType === 'tag_cooccurrence' ? { ...j, lastRunFailed: true, failedRuns7d: 1 }
        : j),
    warnings: [
      { code: 'JOB_STALE', batchType: 'embed_backfill' },
      { code: 'JOB_FAILED', batchType: 'tag_cooccurrence' },
    ],
  },
};

describe('MetricsPage chapters', () => {
  it('renders only the overview chapter at first and switches to another chapter from the menu', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    expect(await screen.findByTestId('kpi-visitors')).toBeInTheDocument();
    expect(chapterButton('개요')).toHaveAttribute('aria-current', 'page');
    expect(screen.queryByLabelText('취향 테스트 퍼널')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('배치 작업')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('서버 상태')).not.toBeInTheDocument();

    await goTo('방문');
    expect(await screen.findByLabelText('취향 테스트 퍼널')).toBeInTheDocument();
    expect(screen.getByLabelText('라이브러리 분석 퍼널')).toBeInTheDocument();
    expect(screen.queryByTestId('kpi-visitors')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('결과 분포')).not.toBeInTheDocument();
    expect(chapterButton('방문')).toHaveAttribute('aria-current', 'page');
    expect(chapterButton('개요')).not.toHaveAttribute('aria-current');

    await goTo('결과');
    expect(await screen.findByLabelText('결과 분포')).toBeInTheDocument();
    expect(screen.queryByLabelText('취향 테스트 퍼널')).not.toBeInTheDocument();

    await goTo('추천');
    expect(await screen.findByLabelText('추천 반응')).toBeInTheDocument();
    expect(screen.getByLabelText('공유')).toBeInTheDocument();
    expect(screen.queryByLabelText('결과 분포')).not.toBeInTheDocument();
  });

  it('writes the chosen chapter into the URL hash', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await screen.findByTestId('kpi-visitors');
    await goTo('결과');
    expect(window.location.hash).toBe('#results');
    await goTo('서버');
    expect(window.location.hash).toBe('#server');
  });

  it('opens the chapter named by the URL hash on load', async () => {
    window.history.replaceState(null, '', '#collection');
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    expect(await screen.findByLabelText('배치 작업')).toBeInTheDocument();
    expect(chapterButton('수집')).toHaveAttribute('aria-current', 'page');
    expect(screen.queryByTestId('kpi-visitors')).not.toBeInTheDocument();
  });

  it('falls back to the overview for an unknown hash', async () => {
    window.history.replaceState(null, '', '#nope');
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    expect(await screen.findByTestId('kpi-visitors')).toBeInTheDocument();
    expect(chapterButton('개요')).toHaveAttribute('aria-current', 'page');
  });

  it('follows hashchange so back and forward switch chapters', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await screen.findByTestId('kpi-visitors');
    // 뒤로 가기처럼 주소만 바뀌고 hashchange 가 오는 경우를 흉내 낸다
    act(() => {
      window.history.replaceState(null, '', '#server');
      window.dispatchEvent(new HashChangeEvent('hashchange'));
    });
    expect(await screen.findByLabelText('서버 상태')).toBeInTheDocument();
    expect(screen.queryByTestId('kpi-visitors')).not.toBeInTheDocument();
    act(() => {
      window.history.replaceState(null, '', window.location.pathname);
      window.dispatchEvent(new HashChangeEvent('hashchange'));
    });
    expect(await screen.findByTestId('kpi-visitors')).toBeInTheDocument();
  });

  it('hides the range selector on the collection and server chapters only', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await screen.findByTestId('kpi-visitors');
    expect(screen.getByRole('group', { name: '기간' })).toBeInTheDocument();

    await goTo('수집');
    await screen.findByLabelText('배치 작업');
    expect(screen.queryByRole('group', { name: '기간' })).not.toBeInTheDocument();

    await goTo('서버');
    await screen.findByLabelText('서버 상태');
    expect(screen.queryByRole('group', { name: '기간' })).not.toBeInTheDocument();

    for (const label of ['방문', '결과', '추천']) {
      await goTo(label);
      await waitFor(() => expect(chapterButton(label)).toHaveAttribute('aria-current', 'page'));
      expect(screen.getByRole('group', { name: '기간' })).toBeInTheDocument();
    }
  });

  it('shows warning, error, visitor and deploy figures on the overview cards', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(statusWithIssues);
    render(<MetricsPage />);
    const warnings = await screen.findByTestId('card-warnings');
    await waitFor(() => expect(warnings).toHaveTextContent('2'));
    expect(warnings).toHaveAttribute('data-tone', 'bad');
    const errors = screen.getByTestId('card-errors');
    expect(errors).toHaveTextContent('8');
    expect(errors).toHaveTextContent('5xx 3회');
    expect(errors).toHaveAttribute('data-tone', 'warn');
    expect(screen.getByTestId('card-visitors')).toHaveTextContent('120');
    const deploy = screen.getByTestId('card-deploy');
    expect(deploy).toHaveTextContent('abcdef1');
    // 기동 시각 UTC 05:47 은 한국 시간으로 14:47 이다
    expect(deploy).toHaveTextContent('2026-11-08 14:47');
  });

  it('shows calm tones on the overview cards when nothing is wrong', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    const warnings = await screen.findByTestId('card-warnings');
    await waitFor(() => expect(warnings).toHaveAttribute('data-tone', 'good'));
    expect(warnings).toHaveTextContent('0');
    expect(screen.getByTestId('card-errors')).toHaveAttribute('data-tone', 'neutral');
  });

  it('moves to the related chapter when an overview card is clicked', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(statusWithIssues);
    render(<MetricsPage />);
    fireEvent.click(await screen.findByTestId('card-warnings'));
    expect(await screen.findByLabelText('배치 작업')).toBeInTheDocument();
    expect(window.location.hash).toBe('#collection');

    await goTo('개요');
    fireEvent.click(await screen.findByTestId('card-errors'));
    expect(await screen.findByLabelText('최근 오류')).toBeInTheDocument();
    expect(window.location.hash).toBe('#server');

    await goTo('개요');
    fireEvent.click(await screen.findByTestId('card-visitors'));
    expect(await screen.findByLabelText('취향 테스트 퍼널')).toBeInTheDocument();
    expect(window.location.hash).toBe('#visits');

    await goTo('개요');
    fireEvent.click(await screen.findByTestId('card-deploy'));
    expect(await screen.findByLabelText('서버 상태')).toBeInTheDocument();
  });

  it('keeps each overview card working when the other request fails', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockRejectedValue(new Error('down'));
    vi.mocked(fetchStatus).mockResolvedValue(statusWithIssues);
    render(<MetricsPage />);
    await screen.findByText('지표를 불러오지 못했습니다');
    await waitFor(() => expect(screen.getByTestId('card-warnings')).toHaveTextContent('2'));
    expect(screen.getByTestId('card-visitors')).toHaveTextContent('-');
    expect(screen.getByTestId('card-visitors')).toHaveTextContent('불러오지 못함');
  });

  it('keeps the visitors card when only the status request fails', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockRejectedValue(new Error('down'));
    render(<MetricsPage />);
    await screen.findByText('운영 상태를 불러오지 못했습니다');
    for (const id of ['card-warnings', 'card-errors', 'card-deploy']) {
      expect(screen.getByTestId(id)).toHaveTextContent('불러오지 못함');
    }
    await waitFor(() => expect(screen.getByTestId('card-visitors')).not.toHaveTextContent('불러오지 못함'));
  });

  // 운영 상태 영역(AI, 남용, 수집, 서버)의 새로고침 버튼은 개요에 없으므로 개요의 오류 문구 옆에서 다시 부를 수 있어야 한다
  it('retries the status request from the overview error', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockRejectedValueOnce(new Error('down')).mockResolvedValue(statusWithIssues);
    render(<MetricsPage />);
    await screen.findByText('운영 상태를 불러오지 못했습니다');
    fireEvent.click(screen.getByRole('button', { name: '운영 상태 다시 불러오기' }));
    await waitFor(() => expect(screen.getByTestId('card-warnings')).toHaveTextContent('2'));
    expect(screen.queryByText('운영 상태를 불러오지 못했습니다')).not.toBeInTheDocument();
  });

  // 카드는 영역이 바뀌면 사라지므로 초점을 새 영역의 메뉴 버튼으로 옮겨 키보드 위치를 잃지 않게 한다
  it('moves focus to the chapter menu after opening a chapter from a card', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(statusWithIssues);
    render(<MetricsPage />);
    const card = await screen.findByTestId('card-warnings');
    await waitFor(() => expect(card).toHaveTextContent('2'));
    card.focus();
    fireEvent.click(card);
    await waitFor(() => expect(chapterButton('수집')).toHaveAttribute('aria-current', 'page'));
    expect(document.activeElement).toBe(chapterButton('수집'));
  });

  it('marks the collection menu with a red dot only when there are warnings', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await waitFor(() => expect(screen.getByTestId('card-warnings')).toHaveAttribute('data-tone', 'good'));
    expect(within(chapterNav()).queryByText('경고 있음')).not.toBeInTheDocument();
    cleanup();

    vi.mocked(fetchStatus).mockResolvedValue(statusWithIssues);
    render(<MetricsPage />);
    await waitFor(() => expect(within(chapterButton('수집')).getByText('경고 있음')).toBeInTheDocument());
    // 5xx 가 있으면 서버, 오류 메뉴에도 점을 찍는다
    expect(within(chapterButton('서버')).getByText('5xx 오류 있음')).toBeInTheDocument();
    expect(within(chapterButton('방문')).queryByText('경고 있음')).not.toBeInTheDocument();
  });

  // 백엔드는 운영 경고(AI, 차단 요청, 브라우저 오류)를 수집 경고와 같은 목록에 담아 보낸다
  it('keeps operations warnings out of the collection warning list', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue({
      ...statusWithIssues,
      collection: {
        ...statusWithIssues.collection,
        warnings: [
          { code: 'JOB_STALE', batchType: 'embed_backfill' },
          { code: 'AI_SPIKE', batchType: 'ai' },
          { code: 'ABUSE_SPIKE', batchType: 'requests' },
        ],
      },
    });
    render(<MetricsPage />);
    await goTo('수집');
    const warnings = await screen.findByLabelText('수집 경고');
    expect(within(warnings).getByText('임베딩 주기 초과')).toBeInTheDocument();
    expect(within(warnings).queryByText(/AI/)).not.toBeInTheDocument();
    expect(within(warnings).queryByText(/차단 요청/)).not.toBeInTheDocument();
  });

  it('counts every warning on the overview card but marks the collection menu only for job warnings', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue({
      ...sampleStatus,
      collection: { ...sampleStatus.collection, warnings: [{ code: 'AI_SPIKE', batchType: 'ai' }] },
    });
    render(<MetricsPage />);
    const card = await screen.findByTestId('card-warnings');
    await waitFor(() => expect(card).toHaveAttribute('data-tone', 'bad'));
    expect(within(card).getByText('경고')).toBeInTheDocument();
    expect(card).toHaveTextContent('1');
    expect(within(chapterButton('수집')).queryByText('경고 있음')).not.toBeInTheDocument();
  });

  it('shows no chapter menu on the token screen', async () => {
    render(<MetricsPage />);
    await waitFor(() => expect(screen.getByLabelText('접근 토큰')).toBeEnabled());
    expect(screen.queryByRole('navigation', { name: '대시보드 영역' })).not.toBeInTheDocument();
  });

  it('shows no chapter menu after a 401 even on a chapter hash', async () => {
    window.history.replaceState(null, '', '#server');
    localStorage.setItem(TOKEN_KEY, 'bad');
    vi.mocked(fetchDashboard).mockRejectedValue(new DashboardAuthError('unauthorized'));
    vi.mocked(fetchStatus).mockRejectedValue(new DashboardAuthError('unauthorized'));
    render(<MetricsPage />);
    expect(await screen.findByText('토큰이 올바르지 않습니다')).toBeInTheDocument();
    expect(screen.queryByRole('navigation', { name: '대시보드 영역' })).not.toBeInTheDocument();
    expect(screen.queryByLabelText('서버 상태')).not.toBeInTheDocument();
  });
});

// 유입원과 캠페인 숫자는 기간을 따르는 대시보드 응답(inflow)에서 온다
const sampleWithInflow: Dashboard = {
  ...sample,
  inflow: {
    sources: [
      { source: 'reddit', visitors: 10, selected: 6, completed: 3 },
      { source: 'direct', visitors: 4, selected: 1, completed: 0 },
    ],
    campaigns: [{ source: 'reddit', campaign: 'r_sideproject', visitors: 7 }],
  },
};

describe('MetricsPage inflow chapter', () => {
  it('shows visits, selections and completions per source with the completion rate', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sampleWithInflow);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await goTo('유입');
    const sources = await screen.findByLabelText('유입원별');
    const reddit = within(sources).getByText('reddit').closest('tr')!;
    for (const value of ['10', '6', '3', '30%']) expect(within(reddit).getByText(value)).toBeInTheDocument();
    // direct 는 꼬리표도 referrer 도 없는 방문이라 한국어 이름으로 보여 준다
    const direct = within(sources).getByText('직접 방문').closest('tr')!;
    expect(within(direct).getByText('0%')).toBeInTheDocument();
    expect(screen.getByRole('group', { name: '기간' })).toBeInTheDocument();
    expect(window.location.hash).toBe('#inflow');
  });

  it('lists visits per campaign', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sampleWithInflow);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await goTo('유입');
    const campaigns = await screen.findByLabelText('캠페인별');
    const row = within(campaigns).getByText('r_sideproject').closest('tr')!;
    expect(within(row).getByText('reddit')).toBeInTheDocument();
    expect(within(row).getByText('7')).toBeInTheDocument();
    // 두 표는 세는 기준이 달라 숫자가 서로 맞지 않을 수 있으므로 표마다 기준을 따로 적는다
    expect(within(screen.getByLabelText('유입원별')).getByText(/첫 방문 유입원으로 셉니다/)).toBeInTheDocument();
    expect(within(campaigns).getByText(/캠페인 링크로 들어온 사람 수/)).toBeInTheDocument();
  });

  // 유입원을 기록하기 전(#90 배포 전)의 방문은 백엔드가 unknown 으로 묶어 보낸다
  it('names visits recorded before inflow tracking as such', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue({
      ...sample, inflow: { sources: [{ source: 'unknown', visitors: 30, selected: 10, completed: 4 }], campaigns: [] },
    });
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await goTo('유입');
    const sources = await screen.findByLabelText('유입원별');
    expect(within(sources).getByText('기록 전')).toBeInTheDocument();
  });

  // 방문자가 ?ref=__proto__ 로 들어오면 그 글자가 유입원으로 저장된다, 이때도 유입 화면이 깨지면 안 된다
  it('renders a source named after an inherited object property as plain text', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue({
      ...sample,
      inflow: {
        sources: [{ source: '__proto__', visitors: 1, selected: 0, completed: 0 }],
        campaigns: [{ source: 'constructor', campaign: 'x', visitors: 1 }],
      },
    });
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await goTo('유입');
    expect(await within(await screen.findByLabelText('유입원별')).findByText('__proto__')).toBeInTheDocument();
    expect(within(screen.getByLabelText('캠페인별')).getByText('constructor')).toBeInTheDocument();
  });

  it('treats an explicit null inflow like a missing one', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue({ ...sample, inflow: null });
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await goTo('유입');
    expect(await screen.findByText('서버가 유입 기록을 보내지 않았습니다')).toBeInTheDocument();
  });

  it('says nothing was recorded when the period has no inflow', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue({ ...sample, inflow: { sources: [], campaigns: [] } });
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await goTo('유입');
    expect(await screen.findByText('이 기간에 기록된 유입이 없습니다')).toBeInTheDocument();
    expect(screen.getByText('캠페인 꼬리표가 붙은 방문이 없습니다')).toBeInTheDocument();
  });

  // 유입 기록이 생기기 전의 백엔드 응답에는 inflow 가 없다, 이때도 화면이 깨지지 않아야 한다
  it('explains that the backend sends no inflow data instead of breaking', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await goTo('유입');
    expect(await screen.findByText('서버가 유입 기록을 보내지 않았습니다')).toBeInTheDocument();
  });
});

// 운영 지표 샘플, 오늘 Groq 는 한도의 절반을 썼고 Gemini 는 한도를 적지 않았으며 Gemini 서킷이 열려 있다
const sampleOps: Ops = {
  overview: {
    visitorsToday: 12, visitorsYesterday: 8, completersToday: 5, completersYesterday: 5,
    aiCallsToday: 40, aiCallsYesterday: 10, blockedToday: 3, blockedYesterday: 0,
    clientErrorsToday: 0, clientErrorsYesterday: 2, inflowYesterday: [],
  },
  ai: {
    providers: [
      { provider: 'groq', callsToday: 500, dailyLimit: 1000, usedPercent: 50 },
      { provider: 'gemini', callsToday: 30, dailyLimit: null, usedPercent: null },
    ],
    today: [
      { provider: 'groq', purpose: 'constraints', outcome: 'ok', calls: 20, units: 3400 },
      { provider: 'gemini', purpose: 'tags', outcome: 'rate_limited', calls: 2, units: 0 },
      { provider: 'cache', purpose: 'constraints', outcome: 'hit', calls: 9, units: 0 },
    ],
    week: [{ provider: 'gemini-embed', purpose: 'backfill', outcome: 'ok', calls: 7, units: 700 }],
    circuits: [{ name: 'groqApi', state: 'CLOSED' }, { name: 'geminiApi', state: 'OPEN' }],
  },
  rejects: { routes: [], topIps: [] },
  clientErrors: { recent: 0, rows: [] },
};
const statusWithOps: Status = { ...sampleStatus, ops: sampleOps };

describe('MetricsPage AI usage chapter', () => {
  it('shows calls per provider against the daily limit and hides the range selector', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(statusWithOps);
    render(<MetricsPage />);
    await goTo('AI');
    const providers = await screen.findByLabelText('제공자별 오늘');
    const groq = within(providers).getByText('Groq').closest('tr')!;
    for (const value of ['500', '1,000', '50%']) expect(within(groq).getByText(value)).toBeInTheDocument();
    // 한도를 서버에 적지 않으면 사용률을 판정하지 않는다
    const gemini = within(providers).getByText('Gemini').closest('tr')!;
    expect(within(gemini).getByText('설정 안 함')).toBeInTheDocument();
    expect(screen.queryByRole('group', { name: '기간' })).not.toBeInTheDocument();
    expect(window.location.hash).toBe('#ai');
  });

  it('names purposes and outcomes in Korean for today and the last 7 days, cache hits included', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(statusWithOps);
    render(<MetricsPage />);
    await goTo('AI');
    const today = await screen.findByLabelText('오늘 호출');
    const chat = within(today).getByText('3,400').closest('tr')!;
    expect(within(chat).getByText('조건 파싱')).toBeInTheDocument();
    expect(within(chat).getByText('성공')).toBeInTheDocument();
    expect(within(within(today).getByText('태그 추출').closest('tr')!).getByText('한도 초과(429)')).toBeInTheDocument();
    expect(within(within(today).getByText('캐시').closest('tr')!).getByText('적중')).toBeInTheDocument();
    const week = screen.getByLabelText('최근 7일 호출');
    const backfill = within(week).getByText('임베딩 백필').closest('tr')!;
    expect(within(backfill).getByText('Gemini 임베딩')).toBeInTheDocument();
  });

  it('shows an open circuit as blocked and lists AI warnings with a red dot on the menu', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue({
      ...statusWithOps,
      collection: { ...statusWithOps.collection, warnings: [{ code: 'AI_SPIKE', batchType: 'ai' }] },
    });
    render(<MetricsPage />);
    await waitFor(() => expect(within(chapterButton('AI')).getByText('경고 있음')).toBeInTheDocument());
    await goTo('AI');
    const circuits = await screen.findByLabelText('서킷 상태');
    expect(within(within(circuits).getByText('Gemini').closest('div')!).getByText('차단')).toBeInTheDocument();
    expect(within(within(circuits).getByText('Groq').closest('div')!).getByText('정상')).toBeInTheDocument();
    expect(within(screen.getByLabelText('AI 경고')).getByText('AI 호출이 평소의 5배 넘게 늘어남')).toBeInTheDocument();
  });

  it('opens the AI chapter from the overview warning card when the first warning is about AI', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue({
      ...statusWithOps,
      collection: { ...statusWithOps.collection, warnings: [{ code: 'AI_QUOTA_NEAR', batchType: 'groq' }] },
    });
    render(<MetricsPage />);
    const card = await screen.findByTestId('card-warnings');
    await waitFor(() => expect(card).toHaveTextContent('1'));
    fireEvent.click(card);
    expect(await screen.findByLabelText('제공자별 오늘')).toBeInTheDocument();
    expect(window.location.hash).toBe('#ai');
  });

  it('explains that the backend sends no operations figures instead of breaking', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await goTo('AI');
    expect(await screen.findByText('서버가 운영 지표를 보내지 않았습니다')).toBeInTheDocument();
  });
});

const LONG_MESSAGE = "TypeError: Cannot read properties of undefined (reading 'appid') at GameCard extra extra extra";
// 거부 요청과 브라우저 오류가 있는 운영 지표다
const statusWithAbuse: Status = {
  ...sampleStatus,
  ops: {
    ...sampleOps,
    rejects: {
      routes: [
        { route: '/api/recommend/match', status: 429, today: 12, week: 40 },
        { route: '/api/taste/questions', status: 403, today: 1, week: 9 },
      ],
      topIps: [{ ipHash: 'a1b2c3d4', count: 15 }],
    },
    clientErrors: {
      recent: 3,
      rows: [
        { kind: 'JS', page: '/ko/steam/match', message: LONG_MESSAGE, count: 5, lastHour: '2026-11-20T03:00:00Z' },
        { kind: 'CSP', page: '/en', message: 'connect-src https://evil.example', count: 1, lastHour: '2026-11-19T15:00:00Z' },
      ],
    },
  },
};

describe('MetricsPage abuse chapter', () => {
  it('lists rejected requests per route with what each status means and hides the range selector', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(statusWithAbuse);
    render(<MetricsPage />);
    await goTo('남용');
    const routes = await screen.findByLabelText('경로별 거부 요청');
    const match = within(routes).getByText('/api/recommend/match').closest('tr')!;
    for (const value of ['429 요청 제한', '12', '40']) expect(within(match).getByText(value)).toBeInTheDocument();
    expect(within(within(routes).getByText('/api/taste/questions').closest('tr')!).getByText('403 거부')).toBeInTheDocument();
    expect(screen.queryByRole('group', { name: '기간' })).not.toBeInTheDocument();
    expect(window.location.hash).toBe('#abuse');
  });

  // 백엔드의 IP 집계는 오늘(한국 날짜) 하루치이고 403 과 429 만 센다, 옆의 7일 표와 헷갈리지 않게 제목과 안내에 밝힌다
  it('lists the most blocked IP hashes and says they count only today and only 403 and 429', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(statusWithAbuse);
    render(<MetricsPage />);
    await goTo('남용');
    const ips = await screen.findByLabelText('오늘 많이 차단된 IP');
    expect(within(within(ips).getByText('a1b2c3d4').closest('tr')!).getByText('15')).toBeInTheDocument();
    expect(within(ips).getByText(/오늘 하루\(한국 날짜\) 403 과 429 만 셉니다/)).toBeInTheDocument();
    expect(within(screen.getByLabelText('경로별 거부 요청')).getByText(/400, 401, 403, 413, 429 를 셉니다/)).toBeInTheDocument();
    expect(within(screen.getByLabelText('경로별 거부 요청')).getByText(/오늘은 한국 날짜 기준/)).toBeInTheDocument();
  });

  it('shows the abuse warning with a red dot and opens this chapter from the overview card', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue({
      ...statusWithAbuse,
      collection: { ...statusWithAbuse.collection, warnings: [{ code: 'ABUSE_SPIKE', batchType: 'requests' }] },
    });
    render(<MetricsPage />);
    await waitFor(() => expect(within(chapterButton('남용')).getByText('경고 있음')).toBeInTheDocument());
    fireEvent.click(screen.getByTestId('card-warnings'));
    const warnings = await screen.findByLabelText('남용 경고');
    expect(within(warnings).getByText('차단 요청(403, 429)이 평소의 5배 넘게 늘어남')).toBeInTheDocument();
    expect(window.location.hash).toBe('#abuse');
  });

  it('says nothing was rejected when there are no rows', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(statusWithOps);
    render(<MetricsPage />);
    await goTo('남용');
    expect(await screen.findByText('7일 동안 거부한 요청이 없습니다')).toBeInTheDocument();
  });
});

describe('MetricsPage browser errors', () => {
  it('shows recent browser errors on the server chapter with the kind, page, short message and last hour in KST', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(statusWithAbuse);
    render(<MetricsPage />);
    await goTo('서버');
    const errors = await screen.findByLabelText('브라우저 오류');
    // recent 는 지금 시간 칸과 바로 앞 칸의 합이라 1~2시간 범위다
    expect(within(errors).getByText('최근 2시간 이내 3회')).toBeInTheDocument();
    // lastHour 는 시간 칸의 시작 시각이라 정확한 시각이 아니다
    expect(within(errors).getByRole('columnheader', { name: '마지막 시간대' })).toBeInTheDocument();
    const js = within(errors).getByText('/ko/steam/match').closest('tr')!;
    expect(within(js).getByText('스크립트')).toBeInTheDocument();
    expect(within(js).getByText('5')).toBeInTheDocument();
    // 03:00 UTC 는 한국 시간 12:00 이다
    expect(within(js).getByText('11-20 12:00')).toBeInTheDocument();
    const message = within(js).getByTitle(LONG_MESSAGE);
    expect(message.textContent!.length).toBeLessThan(LONG_MESSAGE.length);
    expect(within(within(errors).getByText('/en').closest('tr')!).getByText('CSP 위반')).toBeInTheDocument();
  });

  it('shows the browser error warning on the server chapter and marks its menu', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue({
      ...statusWithAbuse,
      collection: { ...statusWithAbuse.collection, warnings: [{ code: 'FRONTEND_ERRORS', batchType: 'frontend' }] },
    });
    render(<MetricsPage />);
    // 5xx 가 없어도 브라우저 오류 경고가 있으면 서버, 오류 메뉴에 점을 찍는다
    await waitFor(() => expect(within(chapterButton('서버')).getByText('경고 있음')).toBeInTheDocument());
    await goTo('서버');
    const warnings = await screen.findByLabelText('브라우저 오류 경고');
    expect(within(warnings).getByText('브라우저 오류가 평소의 5배 넘게 늘어남')).toBeInTheDocument();
  });

  // 화면 읽기 프로그램은 점의 숨은 문구만 듣기 때문에, 5xx 와 경고가 함께 있으면 둘 다 알린다
  it('announces both the 5xx errors and the browser error warning on the server menu', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue({
      ...statusWithAbuse,
      errors: statusWithIssues.errors,
      collection: { ...statusWithAbuse.collection, warnings: [{ code: 'FRONTEND_ERRORS', batchType: 'frontend' }] },
    });
    render(<MetricsPage />);
    await waitFor(() => expect(within(chapterButton('서버')).getByText('5xx 오류와 경고 있음')).toBeInTheDocument());
  });

  it('opens the server chapter from the overview card when the first warning is about browser errors', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue({
      ...statusWithAbuse,
      collection: { ...statusWithAbuse.collection, warnings: [{ code: 'FRONTEND_ERRORS', batchType: 'frontend' }] },
    });
    render(<MetricsPage />);
    const card = await screen.findByTestId('card-warnings');
    await waitFor(() => expect(card).toHaveTextContent('1'));
    fireEvent.click(card);
    expect(await screen.findByLabelText('브라우저 오류 경고')).toBeInTheDocument();
    expect(window.location.hash).toBe('#server');
  });

  it('says there were no browser errors in the last 7 days', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(statusWithOps);
    render(<MetricsPage />);
    await goTo('서버');
    expect(await screen.findByText('7일 동안 브라우저 오류가 없습니다')).toBeInTheDocument();
  });
});

// sampleOps 의 오늘과 어제: 방문 12/8, 완료 5/5, AI 40/10, 차단 3/0, 브라우저 오류 0/2
describe('MetricsPage today cards', () => {
  it('shows today against yesterday and warns only when blocked requests or browser errors grew', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(statusWithOps);
    render(<MetricsPage />);
    const visitors = await screen.findByTestId('today-visitors');
    expect(visitors).toHaveTextContent('12');
    expect(visitors).toHaveTextContent('어제 8 (+4)');
    expect(screen.getByTestId('today-completers')).toHaveTextContent('어제 5 (같음)');
    expect(screen.getByTestId('today-ai')).toHaveTextContent('어제 10 (+30)');
    // AI 호출의 급증은 백엔드 경고(AI_SPIKE)가 판정하므로 이 칸은 색을 바꾸지 않는다
    expect(screen.getByTestId('today-ai')).toHaveAttribute('data-tone', 'neutral');
    expect(screen.getByTestId('today-blocked')).toHaveAttribute('data-tone', 'warn');
    const clientErrors = screen.getByTestId('today-client-errors');
    expect(clientErrors).toHaveTextContent('어제 2 (-2)');
    expect(clientErrors).toHaveAttribute('data-tone', 'neutral');
  });

  it('opens the chapter behind each today card', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(statusWithOps);
    render(<MetricsPage />);
    const cases: [string, string, string][] = [
      ['today-completers', '#visits', '취향 테스트 퍼널'],
      ['today-ai', '#ai', '제공자별 오늘'],
      ['today-blocked', '#abuse', '경로별 거부 요청'],
      ['today-client-errors', '#server', '브라우저 오류'],
      ['today-visitors', '#visits', '취향 테스트 퍼널'],
    ];
    for (const [testId, hash, label] of cases) {
      await goTo('개요');
      fireEvent.click(await screen.findByTestId(testId));
      expect(await screen.findByLabelText(label)).toBeInTheDocument();
      expect(window.location.hash).toBe(hash);
    }
  });

  // 운영 지표 칸이 아예 없는 응답과 null 로 온 응답을 둘 다 본다
  it('leaves out the today cards when the backend sends no operations figures', async () => {
    for (const status of [sampleStatus, { ...sampleStatus, ops: null }]) {
      localStorage.setItem(TOKEN_KEY, 'secret');
      vi.mocked(fetchDashboard).mockResolvedValue(sample);
      vi.mocked(fetchStatus).mockResolvedValue(status);
      render(<MetricsPage />);
      await waitFor(() => expect(screen.getByTestId('card-warnings')).toHaveAttribute('data-tone', 'good'));
      expect(screen.queryByTestId('today-visitors')).not.toBeInTheDocument();
      cleanup();
    }
  });

  // 백엔드는 수집 경고 뒤에 운영 경고를 붙여 보내므로, 섞여 있으면 첫 경고인 수집 쪽으로 간다
  it('counts mixed warnings, names the rest and opens the chapter of the first one', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue({
      ...statusWithOps,
      collection: {
        ...statusWithIssues.collection,
        warnings: [...statusWithIssues.collection.warnings, { code: 'AI_SPIKE', batchType: 'ai' }],
      },
    });
    render(<MetricsPage />);
    const card = await screen.findByTestId('card-warnings');
    await waitFor(() => expect(card).toHaveTextContent('3'));
    expect(card).toHaveTextContent('임베딩 주기 초과 외 2건');
    fireEvent.click(card);
    expect(await screen.findByLabelText('배치 작업')).toBeInTheDocument();
    expect(window.location.hash).toBe('#collection');
  });
});

// 이벤트의 ref 는 백엔드가 길이(32자)만 검사하므로 방문자가 아무 글자나 보낼 수 있다
// 기능 선택 분포와 최근 이벤트 표가 ref 를 이름표로 바꾸므로, 상속 속성 이름이 와도 화면이 깨지면 안 된다
describe('MetricsPage with event refs named after inherited object properties', () => {
  it('renders a feature selection ref like __proto__ as plain text in the results chapter', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue({
      ...sample,
      distribution: { ...sample.distribution, features: [{ code: '__proto__', count: 2 }, { code: 'constructor', count: 1 }] },
    });
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    render(<MetricsPage />);
    await goTo('결과');
    const features = await screen.findByLabelText('기능 선택');
    expect(within(features).getByText('__proto__')).toBeInTheDocument();
    expect(within(features).getByText('constructor')).toBeInTheDocument();
  });

  it('renders a feature selection ref like __proto__ as plain text in the recent events table', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue({
      ...sampleStatus,
      recentEvents: [
        { at: '2026-11-08T05:47:22Z', type: 'FEATURE_SELECT', ref: '__proto__', channel: null, ledgerCode: null, crimeCode: null, genreCode: null },
      ],
    });
    render(<MetricsPage />);
    await goTo('서버');
    const events = await screen.findByLabelText('최근 이벤트');
    expect(within(events).getByText('__proto__')).toBeInTheDocument();
  });
});

// 응답을 테스트가 원하는 때에 돌려주려고 결과를 밖에서 정하는 Promise 를 만든다
function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason: unknown) => void;
  const promise = new Promise<T>((res, rej) => { resolve = res; reject = rej; });
  return { promise, resolve, reject };
}

const dashboardMenu = () => screen.queryByRole('navigation', { name: '대시보드 영역' });

// 예전에는 토큰을 넣자마자 대시보드 틀을 그렸다가 401 을 받고서야 토큰 화면으로 돌아가서, 틀린 토큰으로도 잠깐 들어가진 것처럼 보였다
describe('MetricsPage token check', () => {
  it('keeps the dashboard hidden while a submitted token is checked and never shows it for a rejected token', async () => {
    render(<MetricsPage />);
    const input = await screen.findByLabelText('접근 토큰');
    const dashboard = deferred<Dashboard>();
    const status = deferred<Status>();
    vi.mocked(fetchDashboard).mockReturnValue(dashboard.promise);
    vi.mocked(fetchStatus).mockReturnValue(status.promise);
    fireEvent.change(input, { target: { value: 'wrong' } });
    fireEvent.click(screen.getByRole('button', { name: '열기' }));

    expect(await screen.findByRole('status')).toHaveTextContent('토큰을 확인하는 중');
    expect(screen.getByRole('button', { name: '열기' })).toBeDisabled();
    expect(dashboardMenu()).not.toBeInTheDocument();

    await act(async () => {
      dashboard.reject(new DashboardAuthError('unauthorized'));
      status.reject(new DashboardAuthError('unauthorized'));
    });
    expect(await screen.findByText('토큰이 올바르지 않습니다')).toBeInTheDocument();
    expect(dashboardMenu()).not.toBeInTheDocument();
  });

  it('opens the dashboard as soon as the server accepts the token', async () => {
    render(<MetricsPage />);
    const input = await screen.findByLabelText('접근 토큰');
    const dashboard = deferred<Dashboard>();
    const status = deferred<Status>();
    vi.mocked(fetchDashboard).mockReturnValue(dashboard.promise);
    vi.mocked(fetchStatus).mockReturnValue(status.promise);
    fireEvent.change(input, { target: { value: 'secret' } });
    fireEvent.click(screen.getByRole('button', { name: '열기' }));
    expect(await screen.findByRole('status')).toBeInTheDocument();

    // 두 요청 중 하나만 먼저 성공해도 토큰은 맞은 것이므로 대시보드를 연다
    await act(async () => { status.resolve(sampleStatus); });
    await waitFor(() => expect(dashboardMenu()).toBeInTheDocument());
    expect(screen.queryByText('토큰을 확인하는 중입니다')).not.toBeInTheDocument();
  });

  it('checks a stored token before showing the dashboard', async () => {
    localStorage.setItem(TOKEN_KEY, 'stale');
    const dashboard = deferred<Dashboard>();
    const status = deferred<Status>();
    vi.mocked(fetchDashboard).mockReturnValue(dashboard.promise);
    vi.mocked(fetchStatus).mockReturnValue(status.promise);
    render(<MetricsPage />);

    expect(await screen.findByRole('status')).toHaveTextContent('토큰을 확인하는 중');
    expect(dashboardMenu()).not.toBeInTheDocument();

    await act(async () => {
      dashboard.reject(new DashboardAuthError('unauthorized'));
      status.reject(new DashboardAuthError('unauthorized'));
    });
    expect(await screen.findByLabelText('접근 토큰')).not.toBeDisabled();
    expect(dashboardMenu()).not.toBeInTheDocument();
  });

  // 틀린 토큰 뒤에 맞는 토큰을 넣으면 이전 오류 문구가 대시보드에 남지 않아야 한다
  // 운영 상태 조회가 먼저 성공하면 대시보드가 열리는데, 그때 "토큰이 올바르지 않습니다"가 보이던 문제를 막는다
  it('does not carry the previous token error into the dashboard', async () => {
    localStorage.setItem(TOKEN_KEY, 'wrong');
    vi.mocked(fetchDashboard).mockRejectedValueOnce(new DashboardAuthError('unauthorized'));
    vi.mocked(fetchStatus).mockRejectedValueOnce(new DashboardAuthError('unauthorized'));
    render(<MetricsPage />);
    expect(await screen.findByText('토큰이 올바르지 않습니다')).toBeInTheDocument();

    const dashboard = deferred<Dashboard>();
    vi.mocked(fetchDashboard).mockReturnValue(dashboard.promise);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    fireEvent.change(screen.getByLabelText('접근 토큰'), { target: { value: 'secret' } });
    fireEvent.click(screen.getByRole('button', { name: '열기' }));
    await waitFor(() => expect(dashboardMenu()).toBeInTheDocument());
    expect(screen.queryByText('토큰이 올바르지 않습니다')).not.toBeInTheDocument();
  });

  // 401 이 아닌 실패(요청 제한, 네트워크)는 토큰이 맞다는 증거가 아니므로, 반대쪽 요청의 결과를 기다린다
  it('waits for the other request when one fails without a 401', async () => {
    localStorage.setItem(TOKEN_KEY, 'wrong');
    const status = deferred<Status>();
    vi.mocked(fetchDashboard).mockRejectedValue(new Error('too many requests'));
    vi.mocked(fetchStatus).mockReturnValue(status.promise);
    render(<MetricsPage />);
    await waitFor(() => expect(fetchDashboard).toHaveBeenCalled());
    await act(async () => {});
    expect(screen.getByRole('status')).toHaveTextContent('토큰을 확인하는 중');
    expect(dashboardMenu()).not.toBeInTheDocument();

    await act(async () => { status.reject(new DashboardAuthError('unauthorized')); });
    expect(await screen.findByText('토큰이 올바르지 않습니다')).toBeInTheDocument();
    expect(dashboardMenu()).not.toBeInTheDocument();
  });

  // 서버가 응답하지 않으면 확인 중 화면에 갇히므로 그만두고 다른 토큰을 넣을 길을 둔다
  it('lets the user cancel a check that does not finish', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockReturnValue(deferred<Dashboard>().promise);
    vi.mocked(fetchStatus).mockReturnValue(deferred<Status>().promise);
    render(<MetricsPage />);
    fireEvent.click(await screen.findByRole('button', { name: '취소' }));
    expect(screen.getByLabelText('접근 토큰')).toBeEnabled();
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
    expect(localStorage.getItem(TOKEN_KEY)).toBeNull();
  });

  // 서버에 닿지 못한 것은 토큰이 틀렸다는 뜻이 아니므로, 확인 중 화면에 갇히지 않고 예전처럼 오류를 보여 준다
  it('opens the dashboard with error messages when the server cannot be reached', async () => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockRejectedValue(new Error('down'));
    vi.mocked(fetchStatus).mockRejectedValue(new Error('down'));
    render(<MetricsPage />);
    expect(await screen.findByText('지표를 불러오지 못했습니다')).toBeInTheDocument();
    expect(dashboardMenu()).toBeInTheDocument();
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
  });
});

describe('운영 대시보드', () => {
  beforeEach(() => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
  });

  it('기존 상태 카드와 오늘 지표, 요약을 차트보다 먼저 보여 준다', async () => {
    vi.mocked(fetchStatus).mockResolvedValue(statusWithOps);
    render(<MetricsPage />);
    const chart = await screen.findByLabelText('방문과 완료 추이');
    const cards = screen.getByLabelText('상태 카드');
    const today = screen.getByLabelText('오늘');
    const summary = screen.getByLabelText('요약');
    expect(cards.compareDocumentPosition(today) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(today.compareDocumentPosition(summary) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(summary.compareDocumentPosition(chart) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('개요에 추이와 기능 비중을 표시하고 같은 기간을 다시 조회한다', async () => {
    render(<MetricsPage />);
    expect(await screen.findByLabelText('방문과 완료 추이')).toBeInTheDocument();
    expect(screen.getByLabelText('기능 선택 비중')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '일별 CSV' })).toBeEnabled();
    fireEvent.click(screen.getByRole('button', { name: '지표 새로고침' }));
    await waitFor(() => expect(fetchDashboard).toHaveBeenCalledTimes(2));
    expect(fetchStatus).toHaveBeenCalledTimes(2);
  });

  it('미관측과 재방문 0명을 구분하고 최대 감소 구간을 표시한다', async () => {
    vi.mocked(fetchExplorer).mockResolvedValue({
      tags: [], flows: [], matrix: [],
      cohorts: [{ date: '2026-11-04', visitors: 4, d1: 2, d3: 0, d7: null }], daily: [],
      catalog: { mainGames: 10, indieGames: 3, geminiCovered: 8, gnnEligible: 8, gnnCovered: 6, bgeM3Covered: 10 },
    });
    render(<MetricsPage />);
    await goTo('방문');
    const table = await screen.findByRole('table', { name: '첫 방문일별 재방문율' });
    for (const value of ['50%', '0%', '—']) expect(within(table).getByText(value)).toBeInTheDocument();
    expect(fetchExplorer).toHaveBeenCalledWith('secret', '7d');
    expect(screen.getAllByText(/가장 큰 감소/)).toHaveLength(2);
  });

  it('평가가 없어도 실제 노출과 클릭을 비교한다', async () => {
    vi.mocked(fetchDashboard).mockResolvedValue({
      ...sample,
      recommendations: { totalImpressions: 10, topGames: [], contexts: [
        { context: 'INPUT', impressions: 10, up: 0, down: 0, click: 2, upRate: 0 },
      ] },
    });
    render(<MetricsPage />);
    expect(await screen.findByLabelText('경로별 노출과 클릭')).toBeInTheDocument();
    expect(screen.getByText(/좋아요와 싫어요 기록 없음/)).toBeInTheDocument();
  });

  it('탐색 집계가 거부되면 토큰과 표시 중인 데이터를 지운다', async () => {
    vi.mocked(fetchExplorer).mockRejectedValue(new DashboardAuthError());
    render(<MetricsPage />);
    expect(await screen.findByText('토큰이 올바르지 않습니다')).toBeInTheDocument();
    expect(localStorage.getItem(TOKEN_KEY)).toBeNull();
  });
});

describe('게임과 추천 엔진 탐색', () => {
  beforeEach(() => {
    localStorage.setItem(TOKEN_KEY, 'secret');
    vi.mocked(fetchDashboard).mockResolvedValue(sample);
    vi.mocked(fetchStatus).mockResolvedValue(sampleStatus);
    vi.mocked(fetchExplorer).mockResolvedValue({
      cohorts: [], daily: [],
      catalog: { mainGames: 10, indieGames: 3, geminiCovered: 8, gnnEligible: 8, gnnCovered: 6, bgeM3Covered: 10 },
      tags: [
        { tag1: 'Action', tag2: 'Indie', sharedGames: 5, games1: 10, games2: 8 },
        { tag1: 'Indie', tag2: 'Puzzle', sharedGames: 3, games1: 8, games2: 4 },
      ],
      flows: [
        { source: 'direct', feature: 'TASTE', outcome: 'TEST_COMPLETE', visitors: 2 },
        { source: 'direct', feature: 'UNSELECTED', outcome: 'UNOBSERVED', visitors: 8 },
      ],
      matrix: [
        { context: 'SIMILAR', source: 'GNN', impressions: 10, likes: 0, clicks: 2 },
        { context: 'INPUT', source: 'UNKNOWN', impressions: 5, likes: 1, clicks: 0 },
      ],
    });
  });

  it('선택한 태그의 공동 게임 수를 보여 주고 행렬에서 미기록과 0을 구분한다', async () => {
    render(<MetricsPage />);
    await goTo('게임과 추천 엔진');
    const select = await screen.findByLabelText('기준 태그');
    fireEvent.change(select, { target: { value: 'Puzzle' } });
    expect(screen.getByLabelText('연결 태그')).toHaveTextContent('Indie3개');
    const matrix = screen.getByLabelText('추천 경로별 엔진 반응');
    expect(matrix).toHaveTextContent('출처 미기록');
    fireEvent.click(screen.getByRole('button', { name: '클릭률' }));
    expect(matrix).toHaveTextContent('20%');
    expect(matrix).toHaveTextContent('0%');
    expect(matrix).toHaveTextContent('—');
    expect(window.location.hash).toBe('#explorer');
  });

  it('첫 방문 흐름에서 기능 미선택을 제외할 수 있고 취향과 최근 활동을 보여 준다', async () => {
    window.history.replaceState(null, '', '#explorer');
    render(<MetricsPage />);
    expect(await screen.findByText('방문자 10명')).toBeInTheDocument();
    fireEvent.click(screen.getByLabelText('기능 선택자만'));
    expect(screen.getByText('방문자 2명')).toBeInTheDocument();
    expect(screen.getByLabelText('취향 테스트 4축 분포')).toBeInTheDocument();
    expect(screen.getByLabelText('최근 활동')).toHaveTextContent('분석 완료');
  });

  it('집계 실패 시 재시도를 제공한다', async () => {
    vi.mocked(fetchExplorer).mockRejectedValueOnce(new Error('down'));
    render(<MetricsPage />);
    await goTo('게임과 추천 엔진');
    fireEvent.click(await screen.findByRole('button', { name: '재시도' }));
    expect(await screen.findByLabelText('기준 태그')).toBeInTheDocument();
  });
});
