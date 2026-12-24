import { describe, expect, it } from 'vitest';
import {
  aiOutcomeLabel, aiProviderLabel, aiPurposeLabel, circuitLabel, circuitStateLabel, clientErrorKindLabel, errorTotals, formatKst,
  rejectStatusLabel, versusYesterday, warningsOfKind,
  contextLabel, crimeLabel, eventTypeLabel, featureLabel, flagLabel, ledgerLabel, stepLabel, verdictLabel, formatKstShort, jobLabel, jobState, libraryGenreLabel, sourceLabel, truncate, warningKind, warningText,
} from './format';
import type { CollectionJob } from './types';

describe('libraryGenreLabel', () => {
  it('replaces the middle dot from genreName with a comma', () => {
    const label = libraryGenreLabel('ACTION_SHOOTER');
    expect(label).toBe('액션, 슈팅');
    expect(label).not.toContain('\u00B7');
  });

  it('shows INSUFFICIENT as a Korean phrase', () => {
    expect(libraryGenreLabel('INSUFFICIENT')).toBe('기록 부족');
  });
});

// 테스트 실행 시간대는 vitest.config.ts 에서 UTC 로 고정한다, 그래야 timeZone 옵션을 빼먹어도
// 우연히 통과하는(이 기기의 Node 기본 시간대가 Asia/Seoul 이라) 상황이 생기지 않는다
describe('formatKst / formatKstShort', () => {
  it('converts a UTC instant to KST', () => {
    expect(formatKstShort('2026-11-08T05:47:22Z')).toBe('11-08 14:47');
    expect(formatKst('2026-11-08T05:47:22Z')).toBe('2026-11-08 14:47');
  });

  it('crosses midnight into the next day at the KST boundary', () => {
    expect(formatKstShort('2026-11-08T15:00:00Z')).toBe('11-09 00:00');
  });

  it('stays on the same day just before the KST boundary', () => {
    expect(formatKstShort('2026-11-08T14:59:00Z')).toBe('11-08 23:59');
  });

  it("shows '-' for an invalid date", () => {
    expect(formatKst('not-a-date')).toBe('-');
    expect(formatKstShort('not-a-date')).toBe('-');
  });
});

const baseJob: CollectionJob = {
  batchType: 'steam_catalog', lastStartedAt: '2026-11-20T05:30:00Z', lastFinishedAt: '2026-11-20T06:00:00Z',
  lastProcessed: 39958, lastFailed: 0, lastNote: 'pages=141', lastRunFailed: false, running: false, stuck: false,
  lastSuccessAt: '2026-11-20T06:00:00Z', lastSuccessProcessed: 39958, expectedIntervalHours: 26,
  stale: false, runs7d: 7, failedRuns7d: 0,
};

describe('jobLabel', () => {
  it('names each batch type in Korean and keeps unknown types as they are', () => {
    expect(jobLabel('steam_catalog')).toBe('카탈로그 수집');
    expect(jobLabel('tag_cooccurrence')).toBe('태그 쌍');
    expect(jobLabel('detail_rolling')).toBe('상세 수집');
    expect(jobLabel('embed_backfill')).toBe('임베딩');
    expect(jobLabel('tag_embedding')).toBe('GNN 학습');
    expect(jobLabel('something_new')).toBe('something_new');
  });
});

// 경고와 같은 순서로 판단한다, 기록 없음, 멈춤 추정, 실패, 주기 초과, 실행 중, 정상
describe('jobState', () => {
  it('is 정상 for a finished healthy run', () => {
    expect(jobState(baseJob)).toBe('정상');
  });

  it('is 기록 없음 when the job never ran', () => {
    expect(jobState({ ...baseJob, lastStartedAt: null, stale: true })).toBe('기록 없음');
  });

  it('puts a stuck run ahead of failure', () => {
    expect(jobState({ ...baseJob, stuck: true, lastRunFailed: true, stale: true, lastFinishedAt: null })).toBe('멈춤 추정');
  });

  it('is 기록 없음 before anything else', () => {
    expect(jobState({ ...baseJob, lastStartedAt: null, stuck: true })).toBe('기록 없음');
  });

  it('puts failure ahead of staleness and running', () => {
    expect(jobState({ ...baseJob, lastRunFailed: true, stale: true, running: true })).toBe('실패');
  });

  it('puts staleness ahead of running so a dead process does not look busy', () => {
    expect(jobState({ ...baseJob, stale: true, running: true })).toBe('주기 초과');
  });

  it('is 실행 중 while a fresh run is in progress', () => {
    expect(jobState({ ...baseJob, running: true, lastFinishedAt: null })).toBe('실행 중');
  });
});

describe('warningText', () => {
  it('describes each warning code in Korean', () => {
    expect(warningText({ code: 'JOB_STALE', batchType: 'embed_backfill' })).toBe('임베딩 주기 초과');
    expect(warningText({ code: 'JOB_STUCK', batchType: 'tag_embedding' }))
      .toBe('GNN 학습 24시간 넘게 끝나지 않음 (멈춤 추정)');
    expect(warningText({ code: 'JOB_FAILED', batchType: 'detail_rolling' })).toBe('상세 수집 마지막 실행 실패');
    expect(warningText({ code: 'CATALOG_DROP', batchType: 'steam_catalog' })).toBe('카탈로그 저장 수 5% 넘게 감소');
    expect(warningText({ code: 'DETAIL_NO_WRITES', batchType: 'detail_rolling' }))
      .toBe('상세 수집이 돌았는데 24시간 동안 저장된 리뷰 본문 0');
  });

  it('falls back to the raw code for an unknown warning', () => {
    expect(warningText({ code: 'NEW_CODE', batchType: null })).toBe('NEW_CODE');
    expect(warningText({ code: 'NEW_CODE', batchType: 'tag_embedding' })).toBe('NEW_CODE(GNN 학습)');
  });

  // 디스코드 알림(backend/ops/status_alert.py 의 issue_text)과 같은 문구를 써서 두 곳의 표현이 어긋나지 않게 한다
  it('describes the operations warnings with the same words as the Discord alert', () => {
    expect(warningText({ code: 'AI_QUOTA_NEAR', batchType: 'gemini' })).toBe('AI 일일 한도 80% 넘음 (gemini)');
    expect(warningText({ code: 'AI_SPIKE', batchType: 'ai' })).toBe('AI 호출이 평소의 5배 넘게 늘어남');
    expect(warningText({ code: 'ABUSE_SPIKE', batchType: 'requests' })).toBe('차단 요청(403, 429)이 평소의 5배 넘게 늘어남');
    expect(warningText({ code: 'FRONTEND_ERRORS', batchType: 'frontend' })).toBe('브라우저 오류가 평소의 5배 넘게 늘어남');
  });
});

describe('warningKind', () => {
  it('sorts each warning code into the area that explains it', () => {
    for (const code of ['JOB_STUCK', 'JOB_STALE', 'JOB_FAILED', 'CATALOG_DROP', 'DETAIL_NO_WRITES']) {
      expect(warningKind(code)).toBe('collection');
    }
    expect(warningKind('AI_QUOTA_NEAR')).toBe('ai');
    expect(warningKind('AI_SPIKE')).toBe('ai');
    expect(warningKind('ABUSE_SPIKE')).toBe('abuse');
    expect(warningKind('FRONTEND_ERRORS')).toBe('frontend');
  });

  // 백엔드가 새 경고를 먼저 내보내도 어딘가에는 보이도록, 모르는 코드는 지금까지처럼 수집 경고로 둔다
  it('keeps an unknown code with the collection warnings', () => {
    expect(warningKind('NEW_CODE')).toBe('collection');
  });

  it('picks only the warnings of one kind, keeping their order', () => {
    const warnings = [
      { code: 'AI_SPIKE', batchType: 'ai' },
      { code: 'JOB_STALE', batchType: 'embed_backfill' },
      { code: 'AI_QUOTA_NEAR', batchType: 'groq' },
    ];
    expect(warningsOfKind(warnings, 'ai').map(w => w.code)).toEqual(['AI_SPIKE', 'AI_QUOTA_NEAR']);
    expect(warningsOfKind(warnings, 'collection').map(w => w.code)).toEqual(['JOB_STALE']);
    expect(warningsOfKind(warnings, 'abuse')).toEqual([]);
  });
});

describe('sourceLabel', () => {
  it('names direct and other visits in Korean and keeps every other source as it is', () => {
    expect(sourceLabel('direct')).toBe('직접 방문');
    expect(sourceLabel('other')).toBe('기타');
    expect(sourceLabel('unknown')).toBe('기록 전');
    expect(sourceLabel('reddit')).toBe('reddit');
    expect(sourceLabel('example.com')).toBe('example.com');
  });

  // 유입원은 방문자가 ?ref= 로 마음대로 정할 수 있다, 객체의 상속 속성 이름이 와도 그 글자 그대로 보여 줘야 한다
  // 예전에는 __proto__ 가 Object.prototype 을 돌려줘서 React 가 유입 화면을 그리지 못했다
  it('keeps names of inherited object properties as plain text', () => {
    for (const name of ['__proto__', 'constructor', 'toString', 'hasOwnProperty']) {
      expect(sourceLabel(name)).toBe(name);
      expect(aiProviderLabel(name)).toBe(name);
      expect(aiPurposeLabel(name)).toBe(name);
      expect(aiOutcomeLabel(name)).toBe(name);
      expect(circuitLabel(name)).toBe(name);
      expect(circuitStateLabel(name)).toBe(name);
      expect(clientErrorKindLabel(name)).toBe(name);
      // 원래 있던 이름표도 같은 방식으로 찾는다, 그중 기능 이름표는 방문자가 정하는 이벤트 ref 를 받는다
      expect(featureLabel(name)).toBe(name);
      expect(stepLabel(name)).toBe(name);
      expect(ledgerLabel(name)).toBe(name);
      expect(crimeLabel(name)).toBe(name);
      expect(contextLabel(name)).toBe(name);
      expect(flagLabel(name)).toBe(name);
      expect(jobLabel(name)).toBe(name);
      expect(eventTypeLabel(name, null)).toBe(name);
      expect(verdictLabel({ ledgerCode: name, crimeCode: name, genreCode: null })).toBe(`${name}, ${name}`);
    }
  });

  it('still names the known codes of the original labels in Korean', () => {
    expect(featureLabel('TASTE')).toBe('취향 점술소');
    expect(stepLabel('LANDING_VISIT')).toBe('방문');
    expect(ledgerLabel('PRACTICAL')).toBe('실속파');
    expect(crimeLabel('INNOCENT')).toBe('무죄');
    expect(contextLabel('MATCH')).toBe('매칭');
    expect(flagLabel('similarInterleave')).toBe('인터리빙');
    expect(flagLabel('indieSlot')).toBe('인디 칸');
  });
});

describe('AI labels', () => {
  it('names providers, purposes and outcomes in Korean', () => {
    expect(aiProviderLabel('groq')).toBe('Groq');
    expect(aiProviderLabel('gemini')).toBe('Gemini');
    expect(aiProviderLabel('gemini-embed')).toBe('Gemini 임베딩');
    expect(aiProviderLabel('cache')).toBe('캐시');
    expect(aiPurposeLabel('tags')).toBe('태그 추출');
    expect(aiPurposeLabel('constraints')).toBe('조건 파싱');
    expect(aiPurposeLabel('query')).toBe('검색어 임베딩');
    expect(aiPurposeLabel('backfill')).toBe('임베딩 백필');
    expect(aiOutcomeLabel('ok')).toBe('성공');
    expect(aiOutcomeLabel('rate_limited')).toBe('한도 초과(429)');
    expect(aiOutcomeLabel('circuit_open')).toBe('서킷 차단');
    expect(aiOutcomeLabel('hit')).toBe('적중');
  });

  it('names the Claude fallback and its non-call outcomes', () => {
    expect(aiProviderLabel('claude')).toBe('Claude');
    expect(aiOutcomeLabel('invalid')).toBe('형식 실패');
    expect(aiOutcomeLabel('unusable')).toBe('결과 버림');
    expect(aiOutcomeLabel('busy')).toBe('동시 호출 초과');
    expect(aiOutcomeLabel('quota')).toBe('하루 상한 도달');
    expect(aiOutcomeLabel('quota_error')).toBe('상한 확인 실패');
    expect(circuitLabel('claudeApi')).toBe('Claude');
  });

  it('names circuits and their states, the circuit name by its provider', () => {
    expect(circuitLabel('groqApi')).toBe('Groq');
    expect(circuitLabel('geminiApi')).toBe('Gemini');
    expect(circuitStateLabel('CLOSED')).toBe('정상');
    expect(circuitStateLabel('OPEN')).toBe('차단');
    expect(circuitStateLabel('HALF_OPEN')).toBe('시험 중');
  });

  it('keeps unknown values as they are', () => {
    expect(aiProviderLabel('openai')).toBe('openai');
    expect(aiPurposeLabel('summary')).toBe('summary');
    expect(aiOutcomeLabel('weird')).toBe('weird');
    expect(circuitLabel('steamApi')).toBe('steamApi');
    expect(circuitStateLabel('FORCED_OPEN')).toBe('FORCED_OPEN');
  });
});

describe('rejectStatusLabel / clientErrorKindLabel', () => {
  it('adds what each rejected status means and keeps an unknown status as a number', () => {
    expect(rejectStatusLabel(400)).toBe('400 잘못된 요청');
    // 백엔드 RejectStatsFilter 는 401 도 센다, 관리자 토큰이 틀린 요청이 여기에 잡힌다
    expect(rejectStatusLabel(401)).toBe('401 인증 실패');
    expect(rejectStatusLabel(403)).toBe('403 거부');
    expect(rejectStatusLabel(413)).toBe('413 본문 초과');
    expect(rejectStatusLabel(429)).toBe('429 요청 제한');
    expect(rejectStatusLabel(418)).toBe('418');
  });

  it('names browser error kinds in Korean', () => {
    expect(clientErrorKindLabel('JS')).toBe('스크립트');
    expect(clientErrorKindLabel('CSP')).toBe('CSP 위반');
    expect(clientErrorKindLabel('OTHER')).toBe('OTHER');
  });
});

describe('versusYesterday', () => {
  it('writes yesterday with the signed difference, or says it is the same', () => {
    expect(versusYesterday(12, 8)).toBe('어제 8 (+4)');
    expect(versusYesterday(0, 2)).toBe('어제 2 (-2)');
    expect(versusYesterday(5, 5)).toBe('어제 5 (같음)');
    expect(versusYesterday(1200, 0)).toBe('어제 0 (+1,200)');
  });
});

describe('errorTotals', () => {
  it('sums every count and the 5xx counts separately', () => {
    expect(errorTotals([
      { status: 500, errorCode: 'INTERNAL_ERROR', count: 3 },
      { status: 503, errorCode: 'UPSTREAM_DOWN', count: 1 },
      { status: 404, errorCode: 'NOT_FOUND', count: 5 },
    ])).toEqual({ total: 9, server: 4 });
  });

  it('is zero for no errors', () => {
    expect(errorTotals([])).toEqual({ total: 0, server: 0 });
  });
});

describe('truncate', () => {
  it('keeps short text and cuts long text with an ellipsis', () => {
    expect(truncate('pairs=74389', 10)).toBe('pairs=7438…');
    expect(truncate('pairs=1', 10)).toBe('pairs=1');
    expect(truncate('0123456789', 10)).toBe('0123456789');
  });
});
