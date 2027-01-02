// 관리자 대시보드 응답 타입, 백엔드 MetricsDashboardDTO 와 같은 모양이다
export type Range = 'today' | '7d' | '30d' | 'all';
export interface Step { step: string; visitors: number }
export interface Daily { date: string; visitors: number; testCompletes: number; libraryCompletes: number }
export interface CodeCount { code: string; count: number }
export interface ContextMetric { context: string; impressions: number; up: number; down: number; click: number; upRate: number }
export interface TopGame { appid: number; name: string | null; impressions: number }
export interface ShareStat { linkClicks: number; imageClicks: number; inflows: number; inflowPerClick: number | null }
// 유입원별 방문, 기능 선택, 완료는 모두 사람 수다, 사람은 기간 안의 첫 방문 유입원으로 센다
export interface InflowSource { source: string; visitors: number; selected: number; completed: number }
export interface InflowCampaign { source: string; campaign: string; visitors: number }
export interface Inflow { sources: InflowSource[]; campaigns: InflowCampaign[] }
export interface Dashboard {
  range: Range; from: string; to: string; timezone: string;
  funnels: { taste: Step[]; library: Step[] };
  trend: Daily[];
  distribution: {
    features: CodeCount[]; tasteTypes: CodeCount[]; libraryLedger: CodeCount[];
    libraryCrime: CodeCount[]; libraryGenre: CodeCount[]; libraryRecordedSince: string | null;
  };
  recommendations: { totalImpressions: number; contexts: ContextMetric[]; topGames: TopGame[] };
  shares: { taste: ShareStat; library: ShareStat };
  // 유입 영역이 생기기 전의 백엔드는 이 칸을 보내지 않거나 null 로 보낸다
  inflow?: Inflow | null;
}

// 관리자 운영 상태 응답 타입, 백엔드 MetricsStatusDTO 와 같은 모양이다, 기간과 무관한 지금 상태다
export interface StatusServer { revision: string; startedAt: string; flywayVersion: string | null }
export interface StatusEvent {
  at: string; type: string; ref: string | null; channel: string | null;
  ledgerCode: string | null; crimeCode: string | null; genreCode: string | null;
}
export interface StatusCodeCount { status: number; errorCode: string; count: number }
export interface StatusErrorEntry { at: string; status: number; errorCode: string; route: string }
export interface StatusErrors { since: string; counts: StatusCodeCount[]; recent: StatusErrorEntry[] }
// 수집 상태, 작업이 남긴 기록(jobs)과 실제 DB 상태(data)를 나란히 보여 주려고 둘 다 담는다
// 시각과 개수 칸은 기록이 없으면 null 이다, stuck 은 24시간 넘게 끝나지 않은 실행이고 이때 running 은 false 다
export interface CollectionJob {
  batchType: string;
  lastStartedAt: string | null; lastFinishedAt: string | null;
  lastProcessed: number | null; lastFailed: number | null; lastNote: string | null;
  lastRunFailed: boolean; running: boolean; stuck: boolean;
  lastSuccessAt: string | null; lastSuccessProcessed: number | null;
  expectedIntervalHours: number | null; stale: boolean;
  runs7d: number; failedRuns7d: number;
}
export interface CollectionData {
  games: number; embeddingMissing: number; tagVectorMissing: number;
  textVectorMissing?: number;
  reviewTextWrites24h: number;
  lastFunnelEventAt: string | null; lastImpressionAt: string | null;
}
export interface CollectionFlag { name: string; enabled: boolean }
export interface CollectionWarning { code: string; batchType: string | null }
export interface Collection {
  jobs: CollectionJob[]; data: CollectionData; flags: CollectionFlag[]; warnings: CollectionWarning[];
}
// 운영 지표, 백엔드 MetricsStatusDTO.Ops 와 같은 모양이다
// 방문과 완료는 사람 수, blocked 는 403 과 429 를 더한 수다, 오늘과 어제는 한국 날짜 기준이다
export interface OpsSourceCount { source: string; visitors: number }
export interface OpsOverview {
  visitorsToday: number; visitorsYesterday: number; completersToday: number; completersYesterday: number;
  aiCallsToday: number; aiCallsYesterday: number; blockedToday: number; blockedYesterday: number;
  clientErrorsToday: number; clientErrorsYesterday: number; inflowYesterday: OpsSourceCount[];
}
// callsToday 는 태평양 날짜 기준이다, 한도를 서버에 적지 않으면 dailyLimit 과 usedPercent 가 null 이다
export interface AiProvider { provider: string; callsToday: number; dailyLimit: number | null; usedPercent: number | null }
// units 는 채팅이면 토큰 수, 임베딩이면 보낸 글 수다
export interface AiRow { provider: string; purpose: string; outcome: string; calls: number; units: number }
export interface AiCircuit { name: string; state: string }
export interface OpsAi { providers: AiProvider[]; today: AiRow[]; week: AiRow[]; circuits: AiCircuit[] }
export interface RejectRow { route: string; status: number; today: number; week: number }
// ipHash 는 날마다 바뀌는 소금을 친 해시의 앞부분이다, IP 원문은 백엔드 어디에도 남지 않는다
export interface IpCount { ipHash: string; count: number }
export interface OpsRejects { routes: RejectRow[]; topIps: IpCount[] }
// recent 는 지금 칸과 바로 앞 칸(최대 2시간)의 합이고, rows 는 7일 동안 많이 난 순이다
export interface ClientErrorRow { kind: string; page: string; message: string; count: number; lastHour: string }
export interface OpsClientErrors { recent: number; rows: ClientErrorRow[] }
export interface Ops { overview: OpsOverview; ai: OpsAi; rejects: OpsRejects; clientErrors: OpsClientErrors }

export interface Status {
  server: StatusServer;
  recentEvents: StatusEvent[];
  errors: StatusErrors;
  collection: Collection;
  // 운영 지표 서비스 없이 만든 백엔드 응답에서는 null 이다
  ops?: Ops | null;
}

export interface OperationsDay {
  date: string; visitors: number; completers: number; impressions: number;
  aiCalls: number; blocked: number; clientErrors: number;
}
export interface TagPair { tag1: string; tag2: string; sharedGames: number; games1: number; games2: number }
export interface Flow { source: string; feature: string; outcome: string; visitors: number }
export interface Reaction { context: string; source: string; impressions: number; likes: number; clicks: number }

export interface Explorer {
  tags: TagPair[];
  flows: Flow[];
  matrix: Reaction[];
  daily: OperationsDay[];
  cohorts: { date: string; visitors: number; d1: number | null; d3: number | null; d7: number | null }[];
  catalog: {
    mainGames: number; indieGames: number; geminiCovered: number;
    gnnEligible: number; gnnCovered: number; bgeM3Covered: number;
  };
}

export interface GameHit { appid: number; name: string; image: string | null }
export type Engine = 'GEMINI' | 'GNN' | 'BGE_M3';
export interface InspectedGame extends GameHit {
  tags: string[]; genres: string | null; reviews: number; available: Engine[];
}
export interface SimilarGame extends GameHit { similarity: number; commonTags: string[] }
export interface Ranking { engine: Engine; available: boolean; elapsedMs: number; games: SimilarGame[] }
export interface Comparison { seed: InspectedGame; engines: Ranking[] }
export interface Relationship {
  target: InspectedGame; commonTags: string[]; scores: { engine: Engine; similarity: number | null }[];
}
