-- 덜 알려진 인디 칸의 설명문 벡터(bge-m3, 1024차원), 시드 게임(리뷰 50개 이상) 벡터도 함께 둠
-- games 에 열을 더하면 기존 SELECT g.* 쿼리마다 벡터가 실려 별도 표로 분리함
CREATE TABLE game_text_embeddings (
    appid       BIGINT PRIMARY KEY REFERENCES games(appid) ON DELETE CASCADE,
    embedding   vector(1024) NOT NULL,
    model       VARCHAR(50)  NOT NULL,
    embedded_at TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_game_text_embeddings_hnsw
    ON game_text_embeddings USING hnsw (embedding vector_cosine_ops);

-- 비슷한 게임 추천의 인디 칸 노출을 구분하려고 INDIE 를 추가함
ALTER TABLE recommendation_impression DROP CONSTRAINT chk_impression_source;
ALTER TABLE recommendation_impression ADD CONSTRAINT chk_impression_source
    CHECK (source IS NULL OR source IN ('GEMINI', 'GNN', 'TAG', 'INDIE'));
