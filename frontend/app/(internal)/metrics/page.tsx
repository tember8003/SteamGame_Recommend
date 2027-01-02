"use client";

import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from "react";
import { fetchDashboard, fetchStatus, fetchExplorer, DashboardAuthError } from "./api";
import type { Dashboard, Explorer, Range, Status } from "./types";
import BarList from "./BarList";
import ChapterNav from "./ChapterNav";
import { chapterFromHash } from "./chapters";
import type { ChapterId } from "./chapters";
import GameExplorer from "./GameExplorer";
import ExplorerPanel from "./ExplorerPanel";
import Funnel from "./Funnel";
import InflowPanel from "./InflowPanel";
import OverviewCards, { TodayCards } from "./OverviewCards";
import StatusPanel from "./StatusPanel";
import { Cohorts, Coverage, OverviewCharts, Reactions } from "./Operations";
import TrendChart, { exportDays } from "./TrendChart";
import TypeGrid from "./TypeGrid";
import { contextLabel, crimeLabel, errorTotals, featureLabel, ledgerLabel, libraryGenreLabel, num, pct, ratio, warningsOfKind } from "./format";
import type { WarningKind } from "./format";
import styles from "./dashboard.module.css";

const TOKEN_KEY = "playloom_metrics_token";
const RANGES: { value: Range; label: string }[] = [
  { value: "today", label: "오늘" }, { value: "7d", label: "7일" },
  { value: "30d", label: "30일" }, { value: "all", label: "전체" },
];

// 지금 영역은 주소의 해시가 정한다, 상태를 따로 두지 않아 뒤로/앞으로 가기(hashchange)와 메뉴가 어긋나지 않게 함
const subscribeHash = (onChange: () => void) => {
  window.addEventListener("hashchange", onChange);
  return () => window.removeEventListener("hashchange", onChange);
};
const readHash = () => window.location.hash;
// 서버 렌더와 첫 하이드레이션은 해시를 모르므로 개요로 그린 뒤 해시의 영역으로 바꾼다
const readServerHash = () => "";

export default function MetricsPage() {
  const chapter = chapterFromHash(useSyncExternalStore(subscribeHash, readHash, readServerHash));
  const [data, setData] = useState<Dashboard | null>(null);
  const [explorer, setExplorer] = useState<Explorer | null>(null);
  const [explorerError, setExplorerError] = useState(false);
  const [token, setToken] = useState<string | null>(null);
  const [range, setRange] = useState<Range>("7d");
  const [needToken, setNeedToken] = useState(false);
  // 서버가 토큰을 받아들였는지 아직 모르는 동안이다, 이때는 대시보드 틀을 그리지 않는다
  // 예전에는 토큰을 넣자마자 틀을 그렸다가 401 을 받고 돌아가서, 틀린 토큰으로도 잠깐 들어가진 것처럼 보였다
  // 첫 렌더는 저장된 토큰이 있는지 모르므로 확인 중으로 시작한다
  const [checking, setChecking] = useState(true);
  // 확인 중에 401 이 아닌 실패(요청 제한, 네트워크)로 끝난 요청 수다
  // 이런 실패는 토큰이 맞다는 증거가 아니므로, 두 요청이 모두 이렇게 끝났을 때만 확인을 끝내고 오류를 보여 준다
  const checkFailuresRef = useRef(0);
  // 401 뒤에 입력칸으로 초점을 돌리려고 둔다, 확인 중에 입력칸을 잠그면 초점이 페이지 처음으로 떨어지기 때문이다
  const tokenInputRef = useRef<HTMLInputElement>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [tokenInput, setTokenInput] = useState("");
  const [loadedAt, setLoadedAt] = useState<Date | null>(null);
  // 운영 상태는 대시보드와 따로 관리한다, 기간과 무관한 지금 상태라 range 를 바꿔도 다시 부르지 않는다
  const [status, setStatus] = useState<Status | null>(null);
  const [statusError, setStatusError] = useState<string | null>(null);
  const [statusLoading, setStatusLoading] = useState(true);
  // 요청마다 번호를 매겨, 먼저 보낸 요청이 늦게 응답해도 마지막 요청 것만 반영한다
  const requestIdRef = useRef(0);
  // 운영 상태 조회도 같은 방식으로 늦게 온 응답을 거른다, 대시보드와 번호를 같이 쓰면 기간만 바꿔도(상태는
  // 다시 부르지 않는데도) 번호가 올라가 진행 중인 상태 요청이 자신과 무관한 이유로 버려지므로 따로 둔다
  const statusRequestIdRef = useRef(0);
  const explorerRequestIdRef = useRef(0);
  // 화면 숫자가 실제로 보여 주는 기간이다, 실패하면 기간 버튼을 이 값으로 되돌린다
  const shownRangeRef = useRef<Range>("7d");
  const shellRef = useRef<HTMLDivElement>(null);
  // 카드로 영역을 열면 카드가 화면에서 사라져 초점이 페이지 처음으로 떨어지므로, 새 영역이 그려진 뒤 메뉴 버튼으로 옮긴다
  const focusChapterRef = useRef<ChapterId | null>(null);

  // 대시보드와 운영 상태 둘 중 하나라도 401 을 받으면 토큰 화면으로 간다, 둘 다 같은 토큰을 쓰기 때문이다
  // 두 요청 번호를 함께 올려서, 이미 보낸 뒤 늦게 도착하는 반대쪽의 성공 응답이 토큰 화면을 다시 뒤집지 못하게 한다
  const goToTokenScreen = useCallback((message: string) => {
    requestIdRef.current++;
    statusRequestIdRef.current++;
    explorerRequestIdRef.current++;
    try { localStorage.removeItem(TOKEN_KEY); } catch {}
    setToken(null);
    setData(null);
    setExplorer(null);
    setExplorerError(false);
    setStatus(null);
    setStatusError(null);
    setChecking(false);
    setNeedToken(true);
    setError(message);
  }, []);

  // 첫 문장이 await 라 이펙트에서 호출해도 동기 setState 가 없다
  const load = useCallback(async (t: string, r: Range) => {
    const id = ++requestIdRef.current;
    try {
      const res = await fetchDashboard(t, r);
      if (id !== requestIdRef.current) return; // 그 사이 더 최근 요청이 있었으니 이 응답은 버린다
      setData(res);
      setExplorer(null);
      setExplorerError(false);
      // 기본 지표가 먼저 열리도록 추가 집계는 따로 기다린다
      const explorerId = ++explorerRequestIdRef.current;
      fetchExplorer(t, r).then(result => {
        if (explorerId === explorerRequestIdRef.current) setExplorer(result);
      }).catch(reason => {
        if (explorerId !== explorerRequestIdRef.current) return;
        if (reason instanceof DashboardAuthError) goToTokenScreen("토큰이 올바르지 않습니다");
        else setExplorerError(true);
      });
      shownRangeRef.current = r;
      setNeedToken(false);
      setChecking(false);
      setError(null);
      setLoadedAt(new Date());
    } catch (e) {
      if (id !== requestIdRef.current) return; // 마찬가지로 늦게 온 실패도 버린다
      if (e instanceof DashboardAuthError) {
        goToTokenScreen("토큰이 올바르지 않습니다");
      } else {
        // 서버에 닿지 못한 것은 토큰이 틀렸다는 뜻이 아니다, 다만 반대쪽이 401 일 수 있으니 그 결과도 기다린다
        if (++checkFailuresRef.current >= 2) setChecking(false);
        setError("지표를 불러오지 못했습니다");
        setRange(shownRangeRef.current); // 화면 숫자는 이전 기간 그대로이니 버튼도 그 기간으로 되돌린다
      }
    } finally {
      if (id === requestIdRef.current) setLoading(false);
    }
  }, [goToTokenScreen]);

  // 운영 상태 조회, 첫 로드/토큰 제출/새로고침 버튼에서만 부르고 기간 버튼에는 반응하지 않는다
  const loadStatus = useCallback(async (t: string) => {
    const id = ++statusRequestIdRef.current;
    setStatusLoading(true);
    try {
      const res = await fetchStatus(t);
      if (id !== statusRequestIdRef.current) return;
      setStatus(res);
      setStatusError(null);
      // 두 요청은 같은 토큰을 쓰므로 어느 쪽이든 성공하면 토큰이 맞은 것이다
      setChecking(false);
    } catch (e) {
      if (id !== statusRequestIdRef.current) return;
      if (e instanceof DashboardAuthError) {
        goToTokenScreen("토큰이 올바르지 않습니다");
      } else {
        // 대시보드는 그대로 두고 운영 상태 영역에만 오류를 보인다, 확인 중이면 반대쪽 결과를 기다린다
        if (++checkFailuresRef.current >= 2) setChecking(false);
        setStatusError("운영 상태를 불러오지 못했습니다");
      }
    } finally {
      if (id === statusRequestIdRef.current) setStatusLoading(false);
    }
  }, [goToTokenScreen]);

  useEffect(() => {
    // 이펙트에서 동기로 setState 하지 않으려고 async 로 감싼다, SSR 초기 렌더는 로딩 상태로 고정된다
    (async () => {
      let saved: string | null = null;
      try { saved = localStorage.getItem(TOKEN_KEY); } catch {}
      if (!saved) {
        // 토큰이 없으면 한 틱 미뤄 동기 setState 를 피한다
        await Promise.resolve();
        setNeedToken(true);
        setChecking(false);
        setLoading(false);
        setStatusLoading(false);
        return;
      }
      setToken(saved);
      checkFailuresRef.current = 0;
      await Promise.all([load(saved, "7d"), loadStatus(saved)]);
    })();
  }, [load, loadStatus]);

  // 토큰 화면이 입력을 받을 수 있게 되면 입력칸에 초점을 둔다, 401 뒤에 바로 다시 입력할 수 있게 하려는 것이다
  useEffect(() => {
    if (needToken && !checking) tokenInputRef.current?.focus();
  }, [needToken, checking]);

  function submitToken(e: React.SubmitEvent<HTMLFormElement>) {
    e.preventDefault();
    const t = tokenInput.trim();
    if (!t) return;
    try { localStorage.setItem(TOKEN_KEY, t); } catch {}
    setToken(t);
    setNeedToken(false);
    setChecking(true);
    checkFailuresRef.current = 0;
    // 이전 토큰의 오류 문구를 지운다, 남겨 두면 운영 상태가 먼저 성공해 대시보드가 열릴 때 "토큰이 올바르지 않습니다"가 보인다
    setError(null);
    setLoading(true);
    load(t, range);
    loadStatus(t);
  }

  function chooseRange(r: Range) {
    if (!token || r === range) return;
    setRange(r);
    setLoading(true);
    load(token, r);
  }

  function refresh() {
    if (!token) return;
    setLoading(true);
    load(token, range);
    loadStatus(token);
  }

  function refreshStatus() {
    if (!token) return;
    loadStatus(token);
  }

  function chooseChapter(id: ChapterId) {
    // 해시만 바꾸면 hashchange 로 화면이 따라온다, 같은 id 의 요소가 없어 브라우저가 스크롤을 옮기지 않음
    if (id === chapter.id) return;
    window.location.hash = id;
    // 메뉴는 따라 내려오므로 아래까지 읽다가 영역을 바꾸면 새 영역이 중간부터 보인다, 내용 칸 위가 화면 밖일 때만 올림
    const top = shellRef.current?.getBoundingClientRect().top ?? 0;
    if (top < 0) window.scrollTo({ top: window.scrollY + top });
  }

  function openFromCard(id: ChapterId) {
    focusChapterRef.current = id;
    chooseChapter(id);
  }

  useEffect(() => {
    if (focusChapterRef.current !== chapter.id) return;
    focusChapterRef.current = null;
    shellRef.current?.querySelector<HTMLElement>(`[data-chapter="${chapter.id}"]`)?.focus();
  }, [chapter.id]);

  function forgetToken() {
    // 기다리던 응답이 지운 토큰으로 화면을 다시 띄우지 않게 번호를 올린다
    requestIdRef.current++;
    statusRequestIdRef.current++;
    explorerRequestIdRef.current++;
    setLoading(false);
    try { localStorage.removeItem(TOKEN_KEY); } catch {}
    setToken(null);
    setData(null);
    setExplorer(null);
    setExplorerError(false);
    setStatus(null);
    setStatusError(null);
    setChecking(false);
    setNeedToken(true);
  }

  // 토큰이 없거나, 있어도 서버가 아직 받아들이지 않은 동안은 토큰 화면에 머문다
  // 확인 중에는 같은 토큰을 다시 보내지 않게 입력칸과 버튼을 잠근다
  if (needToken || checking) {
    return (
      <main className={styles.page}>
        <h1 className={styles.title}>Playalike 관리자</h1>
        <form className={styles.tokenForm} onSubmit={submitToken}>
          <label htmlFor="metrics-token">접근 토큰</label>
          <input id="metrics-token" ref={tokenInputRef} type="password" value={tokenInput} disabled={checking}
            onChange={e => setTokenInput(e.target.value)} />
          <button type="submit" disabled={checking}>열기</button>
        </form>
        {/* 확인할 토큰이 아직 없으면(서버 렌더와 저장된 토큰을 읽기 전) 토큰을 확인한다고 쓰지 않는다 */}
        {checking ? <p role="status" className={styles.meta}>{token ? "토큰을 확인하는 중입니다" : "불러오는 중입니다"}</p> : null}
        {/* 서버가 응답하지 않으면 확인이 끝나지 않으므로, 그만두고 다른 토큰을 넣을 수 있게 한다 */}
        {checking && token ? <button type="button" className={styles.ghost} onClick={forgetToken}>취소</button> : null}
        {!checking && error ? <p role="alert" className={styles.error}>{error}</p> : null}
      </main>
    );
  }

  const d = data;
  const sum = (k: "testCompletes" | "libraryCompletes") => d ? d.trend.reduce((a, x) => a + x[k], 0) : 0;
  const shareClicks = d ? d.shares.taste.linkClicks + d.shares.taste.imageClicks
    + d.shares.library.linkClicks + d.shares.library.imageClicks : 0;
  const featureTotal = d ? d.distribution.features.reduce((a, x) => a + x.count, 0) : 0;
  const recordedSince = d?.distribution.libraryRecordedSince ?? null;
  // 이미 숫자가 있으면 다시 불러오는 동안 기간 자리에 진행 표시를 둔다
  let meta = "";
  if (loading && d) meta = "불러오는 중";
  else if (d) meta = `${d.from} ~ ${d.to}${loadedAt ? ` 갱신 ${loadedAt.toLocaleTimeString("ko-KR", { hour: "2-digit", minute: "2-digit" })}` : ""}`;
  // 화면 숫자가 보여 주는 기간의 이름, 요청 중에 누른 버튼이 아니라 받은 응답의 기간을 쓴다
  const shownRangeLabel = RANGES.find(r => r.value === d?.range)?.label ?? "";
  // 운영 경고도 수집 경고와 같은 목록으로 오므로, 메뉴마다 자기 종류의 경고가 있을 때만 점을 찍는다
  const hasWarning = (kind: WarningKind) => !!status && warningsOfKind(status.collection.warnings, kind).length > 0;
  const has5xx = !!status && errorTotals(status.errors.counts).server > 0;
  // 서버, 오류 메뉴는 5xx 와 브라우저 오류 경고를 함께 본다
  // 화면 읽기 프로그램은 점의 숨은 문구만 들으므로 둘 다 있으면 둘 다 알린다
  const hasFrontendWarning = hasWarning("frontend");
  let serverAlert: string | undefined;
  if (has5xx && hasFrontendWarning) serverAlert = "5xx 오류와 경고 있음";
  else if (has5xx) serverAlert = "5xx 오류 있음";
  else if (hasFrontendWarning) serverAlert = "경고 있음";
  const navAlerts: Partial<Record<ChapterId, string>> = {
    ai: hasWarning("ai") ? "경고 있음" : undefined,
    abuse: hasWarning("abuse") ? "경고 있음" : undefined,
    collection: hasWarning("collection") ? "경고 있음" : undefined,
    server: serverAlert,
  };

  const periodActions = (
    <div className={styles.summaryBar}>
      {chapter.id === "overview" && <h2>{shownRangeLabel} 요약</h2>}
      <button type="button" className={styles.ghost} onClick={refresh} disabled={loading}>지표 새로고침</button>
      <button type="button" className={styles.ghost} disabled={!d?.trend.length || loading}
        onClick={() => d && exportDays(d.trend)}>일별 CSV</button>
    </div>
  );

  return (
    <main className={styles.page}>
      <header className={styles.topBar}>
        <h1 className={styles.title}>Playalike 관리자</h1>
        {chapter.usesRange ? (
          <>
            <div className={styles.ranges} role="group" aria-label="기간">
              {RANGES.map(r => (
                <button key={r.value} type="button" aria-pressed={range === r.value} onClick={() => chooseRange(r.value)}>
                  {r.label}
                </button>
              ))}
            </div>
            <span className={styles.meta}>{meta}</span>
          </>
        ) : null}
        <button type="button" className={styles.ghost} onClick={forgetToken}>토큰 지우기</button>
      </header>

      <div className={styles.shell} ref={shellRef}>
        <ChapterNav active={chapter.id} onSelect={chooseChapter} alerts={navAlerts} />

        <div className={styles.content}>
          {chapter.usesRange && chapter.id !== "overview" && periodActions}
          {explorerError && ["overview", "visits", "collection", "explorer"].includes(chapter.id) &&
            <p className={styles.note}>추가 집계를 불러오지 못했습니다 <button className={styles.ghost} onClick={refresh}>재시도</button></p>}
          {/* 대시보드 오류와 첫 로딩 표시는 기간을 쓰는 영역에서만 보인다, 운영 상태 영역(AI, 남용, 수집, 서버)은 운영 상태만 보여 줌 */}
          {chapter.usesRange && error ? <p role="alert" className={styles.error}>{error}</p> : null}
          {chapter.usesRange && loading && !d ? <p className={styles.meta}>불러오는 중</p> : null}

          {chapter.id === "overview" ? (
            <>
              {statusError ? (
                <div className={styles.retryRow}>
                  <p role="alert" className={styles.error}>{statusError}</p>
                  <button type="button" className={styles.ghost} onClick={refreshStatus} disabled={statusLoading}
                    aria-label="운영 상태 다시 불러오기">다시 불러오기</button>
                </div>
              ) : null}
              <OverviewCards
                dashboard={d} dashboardLoading={loading} dashboardError={error} rangeLabel={shownRangeLabel}
                status={status} statusLoading={statusLoading} statusError={statusError} onSelect={openFromCard}
              />
              <TodayCards ops={status?.ops} daily={explorer?.daily} onSelect={openFromCard} />
              {d ? (
                <>
                  {periodActions}
                  <section className={styles.kpis} aria-label="요약">
                    <div data-testid="kpi-visitors"><span>방문자(명)</span><strong>{num(d.funnels.taste[0]?.visitors ?? 0)}</strong></div>
                    <div data-testid="kpi-testCompletes"><span>테스트 완료(회)</span><strong>{num(sum("testCompletes"))}</strong></div>
                    <div data-testid="kpi-libraryCompletes"><span>분석 완료(회)</span><strong>{num(sum("libraryCompletes"))}</strong></div>
                    <div data-testid="kpi-shareClicks"><span>공유(회)</span><strong>{num(shareClicks)}</strong></div>
                  </section>
                  <p className={styles.note}>요약의 방문자는 사람 수, 나머지는 횟수입니다. 퍼널은 모두 사람 수입니다</p>
                  <OverviewCharts data={d} explorer={explorer} />
                </>
              ) : null}
            </>
          ) : null}

          {chapter.id === "inflow" && d ? <InflowPanel inflow={d.inflow} /> : null}

          {chapter.id === "visits" && d ? (
            <>
              <section className={styles.card}>
                <h2>하루별 추이</h2>
                <TrendChart days={d.trend} daily={explorer?.daily} />
              </section>

              <div className={styles.two}>
                <div className={styles.card}><Funnel title="취향 테스트 퍼널" steps={d.funnels.taste} /></div>
                <div className={styles.card}><Funnel title="라이브러리 분석 퍼널" steps={d.funnels.library} /></div>
              </div>
              {explorer && d.range !== "today" && <Cohorts explorer={explorer} />}
              <p className={styles.note}>퍼널은 앞 단계를 거치지 않고 들어온 사람도 셉니다. 사람 수는 브라우저 기준입니다</p>
            </>
          ) : null}

          {chapter.id === "results" && d ? (
            <section className={styles.card} aria-label="결과 분포">
              <h2>결과 분포</h2>
              <h3>기능 선택</h3>
              <BarList ariaLabel="기능 선택" items={d.distribution.features.map(f => ({
                label: featureLabel(f.code), value: f.count, note: pct(f.count, featureTotal),
              }))} />
              <div className={styles.two}>
                <div><h3>취향 유형</h3><TypeGrid counts={d.distribution.tasteTypes} /></div>
                <div>
                  <h3>라이브러리 판정</h3>
                  {recordedSince === null ? <p className={styles.note}>판정 기록 없음</p> : (
                    <>
                      {recordedSince > d.from ? <p className={styles.note}>{recordedSince} 전의 분석에는 판정 기록이 없음</p> : null}
                      <BarList title="장부" ariaLabel="장부 판정" items={d.distribution.libraryLedger.map(c => ({
                        label: ledgerLabel(c.code), code: c.code, value: c.count,
                      }))} />
                      <BarList title="판결문" ariaLabel="판결문 판정" items={d.distribution.libraryCrime.map(c => ({
                        label: crimeLabel(c.code), code: c.code, value: c.count,
                      }))} />
                      <BarList title="장르" ariaLabel="장르 거점" items={d.distribution.libraryGenre.map(c => ({
                        label: libraryGenreLabel(c.code), code: c.code, value: c.count,
                      }))} />
                    </>
                  )}
                </div>
              </div>
            </section>
          ) : null}

          {chapter.id === "recommend" && d ? (
            <>
              <section className={styles.card} aria-label="추천 반응">
                <h2>추천 반응</h2>
                <Reactions data={d} />
                <table className={styles.table}>
                  <thead><tr><th>경로</th><th>노출</th><th>좋아요</th><th>싫어요</th><th>클릭</th><th>좋아요율</th></tr></thead>
                  <tbody>
                    {d.recommendations.contexts.map(c => (
                      <tr key={c.context}><td title={c.context}>{contextLabel(c.context)}</td><td>{num(c.impressions)}</td><td>{num(c.up)}</td>
                        <td>{num(c.down)}</td><td>{num(c.click)}</td><td>{ratio(c.impressions > 0 ? c.upRate : null)}</td></tr>
                    ))}
                  </tbody>
                </table>
              </section>
              <div className={styles.two}>
                <section className={styles.card} aria-label="노출 상위 게임">
                  <h2>노출 상위 게임</h2>
                  {d.recommendations.topGames.length === 0 ? (
                    <p className={styles.note}>아직 노출 데이터가 없습니다</p>
                  ) : (
                    <ol className={styles.topGames}>
                      {d.recommendations.topGames.map(g => (
                        <li key={g.appid}><span>{g.name ?? `appid ${g.appid}`}</span><span>{num(g.impressions)}</span></li>
                      ))}
                    </ol>
                  )}
                </section>
                <section className={styles.card} aria-label="공유">
                  <h2>공유</h2>
                  <table className={styles.table}>
                    <thead><tr><th>대상</th><th>링크</th><th>이미지</th><th>유입</th><th>유입/클릭</th></tr></thead>
                    <tbody>
                      {([["취향", d.shares.taste], ["라이브러리", d.shares.library]] as const).map(([name, s]) => (
                        <tr key={name}><td>{name}</td><td>{num(s.linkClicks)}</td><td>{num(s.imageClicks)}</td>
                          <td>{num(s.inflows)}</td><td>{ratio(s.inflowPerClick)}</td></tr>
                      ))}
                    </tbody>
                  </table>
                </section>
              </div>
            </>
          ) : null}

          {chapter.id === "explorer" && token && (
            <GameExplorer token={token} onUnauthorized={() => goToTokenScreen("토큰이 올바르지 않습니다")} />
          )}
          {chapter.id === "explorer" && d && (
            explorer ? <ExplorerPanel key={d.range} data={explorer} types={d.distribution.tasteTypes}
              status={status} statusError={statusError} /> :
              !explorerError && <p role="status">탐색 지표를 불러오는 중입니다</p>
          )}
          {chapter.id === "collection" && explorer && <Coverage catalog={explorer.catalog} />}
          {chapter.id === "ai" || chapter.id === "abuse" || chapter.id === "collection" || chapter.id === "server" ? (
            <StatusPanel view={chapter.id} status={status} error={statusError} loading={statusLoading} onRefresh={chapter.id === "collection" ? refresh : refreshStatus} />
          ) : null}
        </div>
      </div>
    </main>
  );
}
