import type { ChapterId } from './chapters';
import { errorTotals, formatKst, num, shortRevision, truncate, versusYesterday, warningKind, warningText } from './format';
import type { WarningKind } from './format';
import type { CollectionWarning, Dashboard, OperationsDay, Ops, Status } from './types';
import styles from './dashboard.module.css';

type Tone = 'bad' | 'warn' | 'good' | 'neutral';

function Spark({ points }: { points: number[] }) {
  const max = Math.max(...points, 1);
  const path = points.map((n, i) => [i * 96 / (points.length - 1), 28 - 25 * n / max].join(',')).join(' ');
  return <svg className={styles.spark} viewBox="0 0 96 32" role="img" aria-label={'최근 7일 ' + points.join(', ')}>
    <polygon points={'0,32 ' + path + ' 96,32'} fill="currentColor" opacity=".12" />
    <polyline points={path} fill="none" stroke="currentColor" strokeWidth="2" />
  </svg>;
}

function StatCard({ testId, tone, label, value, sub, onClick, points }: {
  points?: number[]; testId: string; tone: Tone; label: string; value: string; sub: string; onClick: () => void;
}) {
  return (
    <button type="button" className={styles.statCard} data-tone={tone} data-testid={testId} onClick={onClick}>
      <span className={styles.statLabel}>{label}</span>
      <strong className={styles.statValue}>{value}</strong>
      {points && points.length > 1 && points.some(Boolean) && <Spark points={points} />}
      <span className={styles.statSub}>{sub}</span>
    </button>
  );
}

// 숫자가 아직 없을 때의 아랫줄 문구, 대시보드와 운영 상태는 따로 불러와 한쪽만 실패할 수 있으므로 카드마다 따로 정한다
function pendingSub(loading: boolean, error: string | null) {
  if (error) return '불러오지 못함';
  if (loading) return '불러오는 중';
  return '-';
}

// 경고 카드의 아랫줄이 넘치지 않을 만큼만 첫 경고 문구를 보여 준다
const WARNING_SUB_MAX = 24;

// 경고 종류마다 그 경고를 설명하는 영역이다
// 브라우저 오류는 서버, 오류 영역에서 서버 오류와 나란히 본다
const WARNING_CHAPTER: Record<WarningKind, ChapterId> = {
  collection: 'collection', ai: 'ai', abuse: 'abuse', frontend: 'server',
};

// 경고 카드의 색, 아랫줄, 누르면 갈 영역을 정한다, 아직 숫자가 없으면 회색으로 두고 불러오는 상태를 보인다
// 경고가 있으면 첫 경고 문구와 나머지 건수를 보여 주고, 누르면 첫 경고를 설명하는 영역으로 간다
function warningsCard(warnings: CollectionWarning[] | null, pending: string): { tone: Tone; sub: string; target: ChapterId } {
  if (warnings === null) return { tone: 'neutral', sub: pending, target: 'collection' };
  if (warnings.length === 0) return { tone: 'good', sub: '경고 없음', target: 'collection' };
  const first = warnings[0];
  const rest = warnings.length > 1 ? ` 외 ${num(warnings.length - 1)}건` : '';
  return { tone: 'bad', sub: `${truncate(warningText(first), WARNING_SUB_MAX)}${rest}`, target: WARNING_CHAPTER[warningKind(first.code)] };
}

// 차단 요청과 브라우저 오류는 어제보다 늘었을 때만 주의 색으로 칠한다
// 급증 판정(평소의 5배)은 백엔드 경고가 맡으므로, 여기서는 늘었다는 사실만 알린다
const grewTone = (today: number, yesterday: number): Tone => (today > yesterday ? 'warn' : 'neutral');

// 개요의 오늘 카드, 운영 지표(ops.overview)의 오늘과 어제(한국 날짜)를 나란히 보여 준다
// 운영 지표가 없는 백엔드 응답이면 그리지 않는다, 기간을 따르는 아래 요약과 달리 기간 버튼에 반응하지 않는다
export function TodayCards({ ops, daily, onSelect }: { daily?: OperationsDay[]; ops: Ops | null | undefined; onSelect: (id: ChapterId) => void }) {
  if (!ops) return null;
  const o = ops.overview;
  const current = daily?.at(-1);
  const previous = daily?.at(-2);
  return (
    <>
      <section className={`${styles.statCards} ${styles.todayCards}`} aria-label="오늘">
        <StatCard testId="today-visitors" points={daily?.slice(-7).map(day => day.visitors)} tone="neutral" label="오늘 방문(명)" value={num(o.visitorsToday)}
          sub={versusYesterday(o.visitorsToday, o.visitorsYesterday)} onClick={() => onSelect('visits')} />
        <StatCard testId="today-completers" points={daily?.slice(-7).map(day => day.completers)} tone="neutral" label="오늘 완료(명)" value={num(o.completersToday)}
          sub={versusYesterday(o.completersToday, o.completersYesterday)} onClick={() => onSelect('visits')} />
        {current && previous && <StatCard testId="today-impressions" tone="neutral" label="추천 노출(회)"
          points={daily?.slice(-7).map(day => day.impressions)} value={num(current.impressions)}
          sub={versusYesterday(current.impressions, previous.impressions)} onClick={() => onSelect('recommend')} />}
        <StatCard testId="today-ai" points={daily?.slice(-7).map(day => day.aiCalls)} tone="neutral" label="오늘 AI 호출" value={num(o.aiCallsToday)}
          sub={versusYesterday(o.aiCallsToday, o.aiCallsYesterday)} onClick={() => onSelect('ai')} />
        <StatCard testId="today-blocked" points={daily?.slice(-7).map(day => day.blocked)} tone={grewTone(o.blockedToday, o.blockedYesterday)} label="차단 요청"
          value={num(o.blockedToday)} sub={versusYesterday(o.blockedToday, o.blockedYesterday)} onClick={() => onSelect('abuse')} />
        <StatCard testId="today-client-errors" points={daily?.slice(-7).map(day => day.clientErrors)} tone={grewTone(o.clientErrorsToday, o.clientErrorsYesterday)} label="브라우저 오류"
          value={num(o.clientErrorsToday)} sub={versusYesterday(o.clientErrorsToday, o.clientErrorsYesterday)}
          onClick={() => onSelect('server')} />
      </section>
      <p className={styles.note}>오늘과 어제는 한국 시간 기준입니다. 최근 7일에 기록이 있으면 추이선을 표시합니다. 차단은 403과 429의 합계입니다.</p>
    </>
  );
}

// 개요 맨 위의 상태 카드, 누르면 자세한 내용이 있는 영역으로 간다
export default function OverviewCards({
  dashboard, dashboardLoading, dashboardError, rangeLabel, status, statusLoading, statusError, onSelect,
}: {
  dashboard: Dashboard | null; dashboardLoading: boolean; dashboardError: string | null; rangeLabel: string;
  status: Status | null; statusLoading: boolean; statusError: string | null;
  onSelect: (id: ChapterId) => void;
}) {
  const statusPending = pendingSub(statusLoading, statusError);
  // 운영 경고까지 모두 센다, 백엔드가 수집 경고와 같은 목록에 담아 보낸다
  const warnings = status?.collection.warnings ?? null;
  const warningsView = warningsCard(warnings, statusPending);
  const errors = status ? errorTotals(status.errors.counts) : null;
  // 요약의 방문자 칸과 같은 값을 쓴다, 첫 단계(방문) 사람 수임
  const visitors = dashboard ? dashboard.funnels.taste[0]?.visitors ?? 0 : null;

  return (
    <section className={styles.statCards} aria-label="상태 카드">
      <StatCard
        testId="card-warnings" label="경고"
        tone={warningsView.tone}
        value={warnings === null ? '-' : num(warnings.length)}
        sub={warningsView.sub}
        onClick={() => onSelect(warningsView.target)}
      />
      <StatCard
        testId="card-errors" label="최근 오류"
        tone={errors && errors.server > 0 ? 'warn' : 'neutral'}
        value={errors ? num(errors.total) : '-'}
        sub={errors ? `기동 이후, 5xx ${num(errors.server)}회` : statusPending}
        onClick={() => onSelect('server')}
      />
      <StatCard
        testId="card-visitors" label="방문자(명)" tone="neutral"
        value={visitors === null ? '-' : num(visitors)}
        sub={visitors === null ? pendingSub(dashboardLoading, dashboardError) : `${rangeLabel}, 브라우저 기준`}
        onClick={() => onSelect('visits')}
      />
      <StatCard
        testId="card-deploy" label="배포" tone="neutral"
        value={status ? shortRevision(status.server.revision) : '-'}
        sub={status ? `${formatKst(status.server.startedAt)} 기동` : statusPending}
        onClick={() => onSelect('server')}
      />
    </section>
  );
}
