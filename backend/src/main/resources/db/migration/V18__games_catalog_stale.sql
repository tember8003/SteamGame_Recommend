-- 리뷰가 기준 아래로 떨어지거나 Steam 카탈로그 검색에서 빠진 게임은 수집이 더 갱신하지 않아 가격과 할인이 멈춘 채 추천에 남았음
-- 수집이 본 시각을 남기고, 성공한 수집 끝에 오래 안 보인 게임을 표시해 추천 후보에서 뺌, 행은 지우지 않아 검색과 연결 데이터는 그대로 둠
-- 기존 행은 NULL 로 두어 배포 뒤 첫 성공 수집에서 바로 판정되게 함
ALTER TABLE games ADD COLUMN catalog_seen_at TIMESTAMPTZ;
ALTER TABLE games ADD COLUMN catalog_stale BOOLEAN NOT NULL DEFAULT false;

-- 예전 파서가 남긴 HTML 엔티티는 수집이 다시 저장하지 않는 행에 그대로 남아 있어 한 번 풀어 줌
-- &amp; 를 마지막에 풀어야 &amp;quot; 가 &quot; 로 한 단계만 풀림, 파서의 HtmlUtils.htmlUnescape 결과와 같음
-- content_updated_at 을 찍어 다음 임베딩 배치가 고친 설명으로 다시 계산하게 함
UPDATE games
SET description = replace(replace(replace(replace(replace(replace(description,
        '&quot;', '"'), '&#39;', ''''), '&#039;', ''''), '&lt;', '<'), '&gt;', '>'), '&amp;', '&'),
    content_updated_at = now()
WHERE description ~ '&(quot|amp|lt|gt|#39|#039);';
