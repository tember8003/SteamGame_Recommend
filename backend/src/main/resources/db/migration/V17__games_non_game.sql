-- Steam 이 벤치마크 툴, Wallpaper Engine 같은 앱을 게임 유형으로 줘서 추천에 섞였음, 추천 후보에서 빼려고 표시함
-- 행을 지우지 않는 것은 리뷰, 임베딩, 피드백 같은 연결 데이터를 건드리지 않고 검색에는 남기려는 것임
ALTER TABLE games ADD COLUMN non_game BOOLEAN NOT NULL DEFAULT false;

-- 판정 기준은 CatalogUpsertRepository.NON_GAME_TAGS 와 같음, 투표 수 상위 3개 태그 안에 소프트웨어 태그가 있으면 비게임
-- 순위가 낮게 붙은 태그까지 보면 진짜 게임이 빠지고, Design & Illustration 처럼 게임에도 흔한 태그는 목록에서 뺐음
UPDATE games g SET non_game = true
WHERE EXISTS (
    SELECT 1
    FROM (
        SELECT t.name
        FROM game_tags gt
        JOIN tags t ON t.id = gt.tag_id
        WHERE gt.game_id = g.id
        ORDER BY gt.votes DESC, t.name
        LIMIT 3
    ) top
    WHERE top.name IN ('Utilities', 'Software', 'Benchmark', 'Animation & Modeling', 'Audio Production',
                       'Video Production', 'Photo Editing', 'Web Publishing', 'Software Training', 'Accounting')
);
