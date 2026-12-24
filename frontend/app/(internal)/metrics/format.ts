import { genreName } from '@/lib/library/base';
import type { CollectionJob, StatusCodeCount } from './types';

// 숫자는 천 단위 쉼표, 비율은 소수 없는 퍼센트로 표기한다
export const num = (n: number) => n.toLocaleString('ko-KR');
export const pct = (part: number, whole: number) => (whole > 0 ? `${Math.round((part / whole) * 100)}%` : '-');
export const ratio = (r: number | null) => (r === null ? '-' : `${Math.round(r * 100)}%`);
// 2026-11-08 을 11-08 로 줄인다
export const shortDate = (iso: string) => iso.slice(5);

// 이름표 객체에서 그 객체가 직접 가진 키만 찾고, 없으면 원래 글자를 그대로 돌려준다
// 그냥 labels[key] 로 찾으면 __proto__, constructor 같은 상속 속성까지 찾아 문자열이 아닌 값이 나온다
// 유입원(?ref=)과 이벤트 ref 는 방문자가 정할 수 있어서, 그 값 하나로 React 가 대시보드 영역을 그리지 못했다
// 그래서 이름표는 모두 이 함수로만 찾는다, 지금은 백엔드가 정한 값만 받는 이름표도 나중에 입력이 바뀔 수 있어 똑같이 쓴다
const labelOr = (labels: Record<string, string>, key: string) =>
  Object.prototype.hasOwnProperty.call(labels, key) ? labels[key] : key;

const STEP_LABEL: Record<string, string> = {
  LANDING_VISIT: '방문', FEATURE_SELECT: '기능 선택', TEST_START: '테스트 시작',
  TEST_COMPLETE: '테스트 완료', LIBRARY_COMPLETE: '분석 완료', SHARE_CLICK: '공유 클릭',
  SHARE_INFLOW: '공유 유입',
};
export const stepLabel = (step: string) => labelOr(STEP_LABEL, step);

// 기능 이름표, 기능 선택 이벤트의 ref 를 받으므로 방문자가 보낸 아무 글자나 들어올 수 있다
const FEATURE_LABEL: Record<string, string> = { TASTE: '취향 점술소', SIMILAR: '게임 탐색소', LIBRARY: '플레이 기록관' };
export const featureLabel = (code: string) => labelOr(FEATURE_LABEL, code);

// 운영 상태 최근 이벤트 표의 종류 칸, 채널은 SHARE_CLICK 에만 있어 있을 때만 괄호로 붙인다
export const eventTypeLabel = (type: string, channel: string | null) => {
  const label = stepLabel(type);
  return channel ? `${label}(${channel})` : label;
};

// 라이브러리 판정 장부(소비 성향) 이름표, 모르는 코드는 코드 그대로 보여 준다
const LEDGER_LABEL: Record<string, string> = {
  STARTER: '새내기', LEGENDARY_COLLECTOR: '전설의 수집가', COLLECTOR: '수집가',
  EXPLORER: '맛보기 탐험가', PRACTICAL: '실속파', BALANCED: '균형형',
};
export const ledgerLabel = (code: string) => labelOr(LEDGER_LABEL, code);
// 라이브러리 판결문(죄목) 이름표, 모르는 코드는 코드 그대로 보여 준다
const CRIME_LABEL: Record<string, string> = {
  PILE_OF_SHAME: '쌓아두기', ONE_GAME_DEVOTION: '한 게임 올인', GENRE_LOYALIST: '한 장르 고집',
  GENRE_NOMAD: '장르 방랑', INNOCENT: '무죄',
};
export const crimeLabel = (code: string) => labelOr(CRIME_LABEL, code);
// 추천 반응 표의 경로(피드백이 발생한 요청 종류) 이름표, 모르는 코드는 코드 그대로 보여 준다
const CONTEXT_LABEL: Record<string, string> = {
  INPUT: '직접 입력', PROFILE: '프로필', RECENT: '최근 플레이', SIMILAR: '비슷한 게임',
  RANDOM: '무작위', MATCH: '매칭', TASTE: '취향 테스트',
};
export const contextLabel = (context: string) => labelOr(CONTEXT_LABEL, context);

// 유입원 이름표, reddit 이나 google 같은 이름은 그대로 읽히므로 아래 셋만 바꾼다
// direct 는 꼬리표도 referrer 도 없는 방문, other 는 도메인 글자가 규칙에 맞지 않아 묶은 방문이다(lib/inflow.ts)
// unknown 은 유입원을 기록하기 전(#90 배포 전)의 방문이다, 백엔드가 source 가 비어 있는 행을 이 이름으로 묶는다
const SOURCE_LABEL: Record<string, string> = { direct: '직접 방문', other: '기타', unknown: '기록 전' };
export const sourceLabel = (source: string) => labelOr(SOURCE_LABEL, source);

// AI 사용량 이름표다, 값은 백엔드 AiUsageRecorder 와 각 호출부가 api_usage 에 남기는 글자 그대로다
// 모르는 값은 새 용도나 결과가 생긴 것이므로 숨기지 않고 그대로 보여 준다
const AI_PROVIDER_LABEL: Record<string, string> = {
  groq: 'Groq', gemini: 'Gemini', 'gemini-embed': 'Gemini 임베딩', claude: 'Claude', cache: '캐시',
};
// 채팅 용도는 요청의 schemaName(tags, constraints), 임베딩 용도는 query 와 backfill 이다
const AI_PURPOSE_LABEL: Record<string, string> = {
  tags: '태그 추출', constraints: '조건 파싱', query: '검색어 임베딩', backfill: '임베딩 백필',
};
const AI_OUTCOME_LABEL: Record<string, string> = {
  ok: '성공', hit: '적중', miss: '미적중', circuit_open: '서킷 차단', timeout: '시간 초과',
  rate_limited: '한도 초과(429)', server_error: '서버 오류(5xx)', client_error: '요청 오류(4xx)', error: '기타 오류',
  // invalid 는 호출했지만 형식을 못 맞춘 것, 나머지는 호출 수에 들지 않는 기록이다
  invalid: '형식 실패', unusable: '결과 버림', busy: '동시 호출 초과', quota: '하루 상한 도달',
  quota_error: '상한 확인 실패',
};
// 서킷 이름은 resilience4j 인스턴스 이름이다, 어느 제공자를 막는지가 중요해서 제공자 이름으로 보여 준다
const CIRCUIT_LABEL: Record<string, string> = { groqApi: 'Groq', geminiApi: 'Gemini', claudeApi: 'Claude' };
// UNKNOWN 은 백엔드에 서킷 레지스트리가 없어 상태를 알 수 없는 경우다
const CIRCUIT_STATE_LABEL: Record<string, string> = {
  CLOSED: '정상', OPEN: '차단', HALF_OPEN: '시험 중', UNKNOWN: '알 수 없음',
};
export const aiProviderLabel = (provider: string) => labelOr(AI_PROVIDER_LABEL, provider);
export const aiPurposeLabel = (purpose: string) => labelOr(AI_PURPOSE_LABEL, purpose);
export const aiOutcomeLabel = (outcome: string) => labelOr(AI_OUTCOME_LABEL, outcome);
export const circuitLabel = (name: string) => labelOr(CIRCUIT_LABEL, name);
export const circuitStateLabel = (state: string) => labelOr(CIRCUIT_STATE_LABEL, state);

// 개요 오늘 카드의 아랫줄, 어제 숫자와 오늘과의 차이를 부호를 붙여 쓴다(예: "어제 8 (+4)")
export const versusYesterday = (today: number, yesterday: number) => {
  const diff = today - yesterday;
  if (diff === 0) return `어제 ${num(yesterday)} (같음)`;
  return `어제 ${num(yesterday)} (${diff > 0 ? '+' : '-'}${num(Math.abs(diff))})`;
};

// 거부 요청 상태 코드에 뜻을 붙인다, 백엔드 RejectStatsFilter 가 기록하는 상태는 400, 401, 403, 413, 429 다
// 401 은 관리자 토큰이 틀린 요청, 403 은 CORS 와 방화벽 거부, 429 는 요청 횟수 제한이다
const REJECT_STATUS_LABEL: Record<number, string> = {
  400: '잘못된 요청', 401: '인증 실패', 403: '거부', 413: '본문 초과', 429: '요청 제한',
};
export const rejectStatusLabel = (status: number) =>
  REJECT_STATUS_LABEL[status] ? `${status} ${REJECT_STATUS_LABEL[status]}` : String(status);

// 브라우저 오류 종류 이름표, lib/clientErrors.ts 가 JS 와 CSP 두 가지로 보낸다
const CLIENT_ERROR_KIND_LABEL: Record<string, string> = { JS: '스크립트', CSP: 'CSP 위반' };
export const clientErrorKindLabel = (kind: string) => labelOr(CLIENT_ERROR_KIND_LABEL, kind);

// 장르 거점 코드를 한글 이름으로 바꾼다, lib/library/base 의 genreName 이 가운뎃점(U+00B7)으로 묶어 주는 걸 쉼표로 다시 푼다
export const libraryGenreLabel = (code: string) =>
  code === 'INSUFFICIENT' ? '기록 부족' : genreName(code, 'ko').replace(/\u00B7/g, ', ');

// 커밋은 앞 7자리만 보여 준다, unknown 은 그대로 둔다
export const shortRevision = (revision: string) => (revision === 'unknown' ? 'unknown' : revision.slice(0, 7));

// 운영 상태 화면의 시각은 모두 한국 시간으로 고정한다, 실행 환경의 시간대와 무관하게 timeZone 을 지정한다
// 포매터를 모듈에서 한 번만 만들어 두고 매번 재사용한다, en-CA 는 formatToParts 에서 각 칸을 바로 꺼내 쓰기 좋은 포맷이다
const kstFormatter = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
});

// 잘못된 날짜(isNaN)는 null 을 돌려주고, 호출부가 '-' 로 보여 준다
const kstParts = (iso: string) => {
  const parsed = new Date(iso);
  if (isNaN(parsed.getTime())) return null;
  const parts = kstFormatter.formatToParts(parsed);
  const take = (type: string) => parts.find(p => p.type === type)?.value ?? '00';
  return { y: take('year'), m: take('month'), d: take('day'), h: take('hour'), mi: take('minute') };
};

// 기동 시각처럼 전체 날짜가 필요할 때 쓴다(예: "2026-11-08 14:47"), 잘못된 날짜는 '-' 로 보여 준다
export const formatKst = (iso: string) => {
  const p = kstParts(iso);
  return p ? `${p.y}-${p.m}-${p.d} ${p.h}:${p.mi}` : '-';
};

// 표 칸처럼 짧게 "MM-DD HH:mm" 로 쓴다, 잘못된 날짜는 '-' 로 보여 준다
export const formatKstShort = (iso: string) => {
  const p = kstParts(iso);
  return p ? `${p.m}-${p.d} ${p.h}:${p.mi}` : '-';
};

interface Verdictish { ledgerCode: string | null; crimeCode: string | null; genreCode: string | null }

// 최근 이벤트 표의 판정 칸, 장부/판결문/장르 이름을 쉼표로 이어 쓰고 전부 없으면 빈 문자열이다
export const verdictLabel = (e: Verdictish) =>
  [
    e.ledgerCode ? ledgerLabel(e.ledgerCode) : null,
    e.crimeCode ? crimeLabel(e.crimeCode) : null,
    e.genreCode ? libraryGenreLabel(e.genreCode) : null,
  ].filter((v): v is string => v !== null).join(', ');

// verdictLabel 과 짝을 이루는 title 속성용, 원래 코드를 그대로 쉼표로 이어 쓴다
export const verdictCodeTitle = (e: Verdictish) =>
  [e.ledgerCode, e.crimeCode, e.genreCode].filter((v): v is string => v !== null).join(', ');

// 수집 작업(crawl_log 의 batch_type) 이름표, 모르는 종류는 코드 그대로 보여 준다
const JOB_LABEL: Record<string, string> = {
  steam_catalog: '카탈로그 수집', tag_cooccurrence: '태그 쌍', detail_rolling: '상세 수집',
  embed_backfill: '임베딩', tag_embedding: 'GNN 학습',
};
export const jobLabel = (batchType: string) => labelOr(JOB_LABEL, batchType);

// 기능 설정 이름표, 모르는 이름은 그대로 보여 준다
const FLAG_LABEL: Record<string, string> = { similarInterleave: '인터리빙', indieSlot: '인디 칸' };
export const flagLabel = (name: string) => labelOr(FLAG_LABEL, name);

export type JobState = '정상' | '실행 중' | '실패' | '주기 초과' | '기록 없음' | '멈춤 추정';

// 멈춤, 실패, 주기 초과를 실행 중보다 먼저 본다, 프로세스가 죽어 끝나지 않은 기록이 실행 중으로만 보이면 문제가 가려짐
export const jobState = (j: CollectionJob): JobState => {
  if (j.lastStartedAt === null) return '기록 없음';
  if (j.stuck) return '멈춤 추정';
  if (j.lastRunFailed) return '실패';
  if (j.stale) return '주기 초과';
  if (j.running) return '실행 중';
  return '정상';
};

// 백엔드 경고 코드를 한글 문장으로 바꾼다, 모르는 코드는 코드 그대로 두고 작업 이름을 괄호로 붙인다
export const warningText = (w: { code: string; batchType: string | null }) => {
  const job = w.batchType ? jobLabel(w.batchType) : '';
  switch (w.code) {
    case 'JOB_STUCK': return `${job} 24시간 넘게 끝나지 않음 (멈춤 추정)`;
    case 'JOB_STALE': return `${job} 주기 초과`;
    case 'JOB_FAILED': return `${job} 마지막 실행 실패`;
    case 'CATALOG_DROP': return '카탈로그 저장 수 5% 넘게 감소';
    case 'DETAIL_NO_WRITES': return '상세 수집이 돌았는데 24시간 동안 저장된 리뷰 본문 0';
    // 아래 운영 경고 문구는 디스코드 알림(backend/ops/status_alert.py 의 issue_text)과 똑같이 맞춘다
    // AI_QUOTA_NEAR 의 batchType 에는 작업 이름이 아니라 제공자 이름이 들어 있어 그대로 괄호에 넣는다
    case 'AI_QUOTA_NEAR': return `AI 일일 한도 80% 넘음 (${w.batchType ?? ''})`;
    case 'AI_SPIKE': return 'AI 호출이 평소의 5배 넘게 늘어남';
    case 'ABUSE_SPIKE': return '차단 요청(403, 429)이 평소의 5배 넘게 늘어남';
    case 'FRONTEND_ERRORS': return '브라우저 오류가 평소의 5배 넘게 늘어남';
    default: return job ? `${w.code}(${job})` : w.code;
  }
};

// 경고를 설명하는 영역의 종류다, 백엔드는 운영 경고를 수집 경고와 같은 목록에 담아 보내므로 화면에서 나눈다
export type WarningKind = 'collection' | 'ai' | 'abuse' | 'frontend';

// 모르는 코드는 수집으로 둔다, 백엔드가 새 경고를 먼저 내보내도 지금까지처럼 수집 영역에는 보이게 하려는 것이다
export const warningKind = (code: string): WarningKind => {
  switch (code) {
    case 'AI_QUOTA_NEAR':
    case 'AI_SPIKE': return 'ai';
    case 'ABUSE_SPIKE': return 'abuse';
    case 'FRONTEND_ERRORS': return 'frontend';
    default: return 'collection';
  }
};

// 한 종류의 경고만 순서대로 고른다, 영역과 메뉴의 빨간 점이 모두 이 함수로 자기 경고를 찾는다
export const warningsOfKind = <W extends { code: string }>(warnings: W[], kind: WarningKind): W[] =>
  warnings.filter(w => warningKind(w.code) === kind);

// 기동 이후 오류 횟수 합계와 그중 5xx 합계, 횟수에는 경로 없음(404)도 섞여 있어 서버 탓인 5xx 를 따로 센다
export const errorTotals = (counts: StatusCodeCount[]) => ({
  total: counts.reduce((a, c) => a + c.count, 0),
  server: counts.reduce((a, c) => a + (c.status >= 500 ? c.count : 0), 0),
});

// 긴 글을 max 글자에서 자르고 말줄임표를 붙인다, 전체 글은 호출부가 title 에 둔다
export const truncate = (text: string, max: number) => (text.length > max ? `${text.slice(0, max)}…` : text);
