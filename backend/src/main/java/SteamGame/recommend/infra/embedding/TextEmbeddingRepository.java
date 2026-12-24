package SteamGame.recommend.infra.embedding;

import SteamGame.recommend.domain.game.MainPool;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

// 덜 알려진 인디 칸의 bge-m3 설명문 벡터(game_text_embeddings) 조회 전담
@Repository
public class TextEmbeddingRepository {

    private static final String FIND_INDIE_NEAREST_SQL = """
            SELECT g.appid, r.total_reviews, r.positive_percentage
            FROM game_text_embeddings te
            JOIN games g ON g.appid = te.appid
            JOIN reviews r ON r.appid = g.appid
            WHERE r.total_reviews BETWEEN ? AND ?
              AND r.positive_percentage >= ?
              AND NOT g.non_game AND NOT g.catalog_stale
              AND (CAST(? AS boolean) IS NULL OR g.korean_support = CAST(? AS boolean))
              AND (CAST(? AS boolean) IS NULL OR g.is_free = CAST(? AS boolean))
              AND g.appid <> ALL (CAST(? AS bigint[]))
            ORDER BY te.embedding <=> CAST(? AS vector)
            LIMIT ?
            """;

    private final JdbcTemplate jdbc;

    public TextEmbeddingRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // 시드 게임의 설명문 벡터 리터럴을 읽음, 없으면 null
    public String findEmbeddingText(long appid) {
        return jdbc.query(
                "SELECT embedding::text FROM game_text_embeddings WHERE appid = ?",
                rs -> rs.next() ? rs.getString(1) : null,
                appid);
    }

    // 조인 필터 뒤에도 후보 k개를 채우려고 이 트랜잭션 안에서만 relaxed_order 반복 탐색과 조회 제한 시간을 걺
    // 제외 목록이 비어 있으면 빈 배열 '{}' 을 넘겨 ALL 조건이 항상 참이 되게 함
    @Transactional
    public List<IndieHit> findIndieNearest(String seedVec, Boolean korean, Boolean free,
                                           Collection<Long> excludeAppids, int minPositive, int k, int timeoutMs) {
        if (seedVec == null || k <= 0) {
            return List.of();
        }
        jdbc.execute("SET LOCAL hnsw.iterative_scan = relaxed_order");
        if (timeoutMs > 0) {
            jdbc.queryForObject("SELECT set_config('statement_timeout', ?, true)", String.class, timeoutMs + "ms");
        }
        String excluded = (excludeAppids == null || excludeAppids.isEmpty())
                ? "{}"
                : excludeAppids.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}"));
        return jdbc.query(
                FIND_INDIE_NEAREST_SQL,
                (rs, i) -> new IndieHit(
                        rs.getLong("appid"),
                        rs.getInt("total_reviews"),
                        rs.getBigDecimal("positive_percentage")),
                MainPool.INDIE_MIN_REVIEWS,
                MainPool.MIN_REVIEWS - 1,
                minPositive,
                korean,
                korean,
                free,
                free,
                excluded,
                seedVec,
                k);
    }
}
