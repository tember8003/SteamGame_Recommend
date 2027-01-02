package SteamGame.recommend.domain.metrics.repository;

import SteamGame.recommend.domain.game.MainPool;
import SteamGame.recommend.domain.graph.dto.GraphNode;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.List;

// 관리자 탐색은 노출 기록이나 외부 모델 호출 없이 같은 스냅샷의 저장 벡터만 비교한다
@Repository
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class GameExplorerQueries {
    private final JdbcTemplate jdbc;

    public GameExplorerQueries(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public enum Engine {
        GEMINI("g.embedding"), GNN("g.tag_embedding"), BGE_M3("te.embedding");

        private final String column;
        Engine(String column) {
            this.column = column;
        }
    }

    public record Game(long appid, String name, String image, String genres, int reviews,
                       List<String> tags, List<Engine> available) {}
    public record Neighbor(long appid, String name, String image, double similarity, List<String> commonTags) {}
    public record Ranking(Engine engine, boolean available, long elapsedMs, List<Neighbor> games) {}
    public record Comparison(Game seed, List<Ranking> engines) {}
    public record Score(Engine engine, Double similarity) {}
    public record Relationship(Game target, List<String> commonTags, List<Score> scores) {}

    private static final String ELIGIBLE = "NOT g.non_game AND NOT g.catalog_stale AND g.review_count >= "
            + MainPool.MIN_REVIEWS;
    private static final String TEXT_JOIN =
            " LEFT JOIN game_text_embeddings te ON te.appid = g.appid AND te.model = 'bge-m3' ";

    public List<GraphNode> search(String query) {
        String term = query == null ? "" : query.strip();
        if (term.isEmpty() || term.length() > 255) return List.of();
        return jdbc.query("""
                SELECT g.appid, g.name, g.image_url FROM games g
                WHERE (g.appid::text = ? OR strpos(lower(g.name), lower(?)) > 0) AND %s
                ORDER BY (g.appid::text = ?) DESC, (lower(g.name) = lower(?)) DESC, g.review_count DESC, g.appid
                LIMIT 12
                """.formatted(ELIGIBLE), (rs, i) -> new GraphNode(rs.getLong(1), rs.getString(2), rs.getString(3)),
                term, term, term, term);
    }

    public Game game(long appid) {
        return jdbc.query("""
                SELECT g.appid, g.name, g.image_url, g.genres, g.review_count,
                       ARRAY(SELECT t.name FROM game_tags gt JOIN tags t ON t.id = gt.tag_id
                             WHERE gt.game_id = g.id ORDER BY gt.votes DESC, t.name) AS tags,
                       g.embedding IS NOT NULL AS gemini, g.tag_embedding IS NOT NULL AS gnn,
                       te.embedding IS NOT NULL AS bge_m3
                FROM games g %s WHERE g.appid = ? AND %s
                """.formatted(TEXT_JOIN, ELIGIBLE), (rs, i) -> {
            var available = new java.util.ArrayList<Engine>();
            for (Engine engine : Engine.values()) {
                if (rs.getBoolean(engine.name())) available.add(engine);
            }
            return new Game(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getInt(5),
                    List.of((String[]) rs.getArray("tags").getArray()), available);
        }, appid).stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    public Comparison compare(long appid) {
        Game seed = game(appid);
        return new Comparison(seed, Arrays.stream(Engine.values()).map(engine -> rank(seed, engine)).toList());
    }

    public Ranking neighbors(long appid, Engine engine) {
        return rank(game(appid), engine);
    }

    private Ranking rank(Game seed, Engine engine) {
        if (!seed.available().contains(engine)) return new Ranking(engine, false, 0, List.of());
        long start = System.nanoTime();
        String join = engine == Engine.BGE_M3 ? TEXT_JOIN : "";
        String vector = jdbc.queryForObject("SELECT " + engine.column + "::text FROM games g" + join
                + " WHERE g.appid = ?", String.class, seed.appid());
        // 정렬식에 거리 연산자를 그대로 두어 HNSW 인덱스를 쓸 수 있게 한다
        List<Neighbor> games = jdbc.query("""
                WITH nearest AS (
                    SELECT g.id, g.appid, g.name, g.image_url, %1$s <=> ?::vector AS distance
                    FROM games g %2$s WHERE %3$s AND g.appid <> ? AND %1$s IS NOT NULL
                    ORDER BY %1$s <=> ?::vector LIMIT 10
                )
                SELECT n.appid, n.name, n.image_url, 1 - n.distance,
                       ARRAY(SELECT t.name FROM game_tags gt JOIN tags t ON t.id = gt.tag_id
                             WHERE gt.game_id = n.id AND t.name = ANY(?::text[]) ORDER BY gt.votes DESC, t.name)
                FROM nearest n WHERE n.distance < 'Infinity'::float8 ORDER BY n.distance, n.appid
                """.formatted(engine.column, join, ELIGIBLE),
                (rs, i) -> new Neighbor(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getDouble(4),
                        List.of((String[]) rs.getArray(5).getArray())),
                vector, seed.appid(), vector, seed.tags().toArray(String[]::new));
        return new Ranking(engine, true, (System.nanoTime() - start) / 1_000_000, games);
    }

    public Relationship relationship(long appid, long targetAppid) {
        Game seed = game(appid);
        Game target = game(targetAppid);
        List<Score> scores = jdbc.queryForObject("""
                SELECT 1 - (a.embedding <=> b.embedding), 1 - (a.tag_embedding <=> b.tag_embedding),
                       1 - (ta.embedding <=> tb.embedding)
                FROM games a JOIN games b ON b.appid = ?
                LEFT JOIN game_text_embeddings ta ON ta.appid = a.appid AND ta.model = 'bge-m3'
                LEFT JOIN game_text_embeddings tb ON tb.appid = b.appid AND tb.model = 'bge-m3'
                WHERE a.appid = ?
                """, (rs, i) -> {
            var result = new java.util.ArrayList<Score>();
            for (Engine engine : Engine.values()) {
                Double value = rs.getObject(engine.ordinal() + 1, Double.class);
                result.add(new Score(engine, value != null && Double.isFinite(value) ? value : null));
            }
            return result;
        }, targetAppid, appid);
        return new Relationship(target, seed.tags().stream().filter(target.tags()::contains).toList(), scores);
    }
}
