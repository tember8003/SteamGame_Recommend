-- 유료 AI 제공자의 하루 호출 수, 호출 전에 한 줄 upsert 로 자리를 확보해 동시 요청이 와도 상한을 넘지 않게 한다
-- day 는 태평양 날짜다, 관리자 화면의 오늘 사용률과 같은 기준으로 센다
CREATE TABLE ai_daily_quota (
    day      DATE        NOT NULL,
    provider VARCHAR(16) NOT NULL,
    used     INT         NOT NULL,
    PRIMARY KEY (day, provider)
);
