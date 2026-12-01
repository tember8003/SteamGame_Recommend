-- 할인, 원화 가격, 기기 호환 등급을 카탈로그 수집이 함께 채운다
-- original_price 는 할인 중일 때만 값이 있다, 할인이 없으면 null 이고 price 가 정가다
-- discount_end_at 은 스팀이 준 할인 종료 시각이다, 수집이 하루 한 번이라 끝난 할인을 조회할 때 이 시각으로 거른다
-- price_krw, original_price_krw 는 KR 로 한 번 더 조회한 값이다, 단위는 price 와 같이 원의 1/100 이다(₩6,750 은 675000)
-- discount_end_at_krw 는 원화 할인의 종료 시각이다, 두 패스가 따로 돌아 한쪽이 실패해도 다른 통화의 끝난 할인이 남지 않게 나눈다
-- deck_compat, machine_compat 은 스팀 호환 등급이다, 0 미확인, 1 미지원, 2 플레이 가능, 3 검증됨
-- 모두 비어 있어도 되는 칼럼 추가라 테이블을 다시 쓰지 않는다, 다음 카탈로그 수집에서 채워진다
ALTER TABLE games
    ADD COLUMN original_price     INTEGER,
    ADD COLUMN discount_end_at    TIMESTAMPTZ,
    ADD COLUMN price_krw          INTEGER,
    ADD COLUMN original_price_krw INTEGER,
    ADD COLUMN discount_end_at_krw TIMESTAMPTZ,
    ADD COLUMN deck_compat        SMALLINT,
    ADD COLUMN machine_compat     SMALLINT;
