-- 운영 지표: 유입원, AI 호출, 거부 요청, 프론트 오류 (docs/admin-ops-plan.md 1단계)

-- 첫 방문의 유입원, LANDING_VISIT 에만 채운다
-- source 는 ?ref= 나 utm_source 를 소문자로, 없으면 referrer 도메인을 reddit, google 같은 이름으로 묶은 값이다, 없으면 direct
-- campaign 은 utm_campaign, landing 은 처음 들어온 경로에서 언어 접두어를 뗀 값이다
-- referrer 원문과 쿼리 전체는 저장하지 않는다
ALTER TABLE funnel_event
    ADD COLUMN source   VARCHAR(32),
    ADD COLUMN campaign VARCHAR(64),
    ADD COLUMN landing  VARCHAR(64);
ALTER TABLE funnel_event ADD CONSTRAINT chk_funnel_event_inflow
    CHECK (event_type = 'LANDING_VISIT' OR (source IS NULL AND campaign IS NULL AND landing IS NULL));

-- AI 호출 집계, 한 시간 칸마다 제공자, 용도, 결과별로 더한다
-- units 는 채팅이면 응답의 토큰 수, 임베딩이면 보낸 글 수다
CREATE TABLE api_usage (
    hour     TIMESTAMPTZ NOT NULL,
    provider VARCHAR(16) NOT NULL,
    purpose  VARCHAR(24) NOT NULL,
    outcome  VARCHAR(16) NOT NULL,
    calls    BIGINT      NOT NULL DEFAULT 0,
    units    BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (hour, provider, purpose, outcome)
);

-- 거부한 요청 집계(400, 401, 403, 413, 429), 경로는 /api 아래 세 마디까지만 남긴다
CREATE TABLE request_reject (
    hour   TIMESTAMPTZ NOT NULL,
    route  VARCHAR(64) NOT NULL,
    status SMALLINT    NOT NULL,
    count  BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (hour, route, status)
);

-- 브라우저가 보낸 오류 집계, kind 는 JS(스크립트 오류, 처리 안 된 Promise 거부) 또는 CSP(보안 정책 위반)
-- page 는 쿼리와 식별자를 지운 경로, message 는 공백을 줄이고 URL 쿼리를 지운 200자 이하 문구다
CREATE TABLE client_error (
    hour    TIMESTAMPTZ  NOT NULL,
    kind    VARCHAR(8)   NOT NULL,
    page    VARCHAR(64)  NOT NULL,
    message VARCHAR(200) NOT NULL,
    count   BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (hour, kind, page, message),
    CONSTRAINT chk_client_error_kind CHECK (kind IN ('JS', 'CSP'))
);
