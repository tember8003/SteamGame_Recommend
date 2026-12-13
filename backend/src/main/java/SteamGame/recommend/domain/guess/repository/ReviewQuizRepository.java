package SteamGame.recommend.domain.guess.repository;

import SteamGame.recommend.domain.game.entity.Game;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.Collectors;

@Repository
public class ReviewQuizRepository {
    public static final List<String> SNAPSHOT_COLUMNS = List.of(
            "batch_id", "appid", "status", "pos_review_id", "pos_language", "pos_created_at",
            "pos_text", "pos_text_sha256", "pos_text_ko", "pos_text_ko_sha256",
            "neg_review_id", "neg_language", "neg_created_at", "neg_text", "neg_text_sha256",
            "neg_text_ko", "neg_text_ko_sha256", "fetched_at", "review_model", "review_prompt_version",
            "translation_model", "translation_prompt_version", "approved_at");
    private final JdbcTemplate jdbc;

    public ReviewQuizRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Candidate(Game game, String positiveText, String negativeText,
                            String positiveTextKo, String negativeTextKo) {}

    // 같은 게임의 문제가 여러 개여도 출제 기회가 늘어나지 않도록 게임별 한 문제만 뽑는다
    public List<Candidate> findApprovedCandidates() {
        return jdbc.query("""
                SELECT * FROM (
                    SELECT DISTINCT ON (q.appid) q.appid, g.name, g.image_url, g.description,
                        q.pos_text, q.neg_text, q.pos_text_ko, q.neg_text_ko
                    FROM review_quiz_items q JOIN games g ON g.appid=q.appid
                    WHERE q.status='APPROVED'
                        AND g.name IS NOT NULL AND g.name ~ '[^[:space:]]'
                        AND g.image_url IS NOT NULL AND g.image_url ~ '[^[:space:]]'
                    ORDER BY q.appid, random()
                ) candidates ORDER BY random()
                """, (rs, row) -> {
            Game g = new Game();
            g.setAppid(rs.getLong("appid"));
            g.setName(rs.getString("name"));
            g.setImageUrl(rs.getString("image_url"));
            g.setDescription(rs.getString("description"));
            return new Candidate(g, rs.getString("pos_text"), rs.getString("neg_text"),
                    rs.getString("pos_text_ko"), rs.getString("neg_text_ko"));
        });
    }

    // 반대편 리뷰 ID 재사용도 막기 위해 검증과 삽입 사이에 다른 import가 끼어들지 못하게 한다
    public void lockImports() { jdbc.execute("LOCK TABLE review_quiz_items IN SHARE ROW EXCLUSIVE MODE"); }

    public boolean gameExists(long appid) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM games WHERE appid=?)", Boolean.class, appid));
    }

    public List<Map<String, Object>> findByReviewIds(String positive, String negative) {
        return jdbc.query("SELECT " + String.join(",", SNAPSHOT_COLUMNS)
                + " FROM review_quiz_items WHERE pos_review_id IN (?,?) OR neg_review_id IN (?,?)",
                (rs, row) -> {
                    Map<String, Object> values = new LinkedHashMap<>();
                    for (String column : SNAPSHOT_COLUMNS) {
                        Object value = column.endsWith("_at")
                                ? rs.getObject(column, OffsetDateTime.class).toInstant()
                                : column.equals("appid") ? rs.getLong(column) : rs.getString(column);
                        values.put(column, value);
                    }
                    return values;
                }, positive, negative, positive, negative);
    }

    public void insert(Map<String, Object> snapshot) {
        Object[] args = SNAPSHOT_COLUMNS.stream().map(snapshot::get)
                .map(value -> value instanceof Instant instant ? instant.atOffset(ZoneOffset.UTC) : value).toArray();
        jdbc.update("INSERT INTO review_quiz_items (" + String.join(",", SNAPSHOT_COLUMNS) + ") VALUES ("
                + SNAPSHOT_COLUMNS.stream().map(c -> "?").collect(Collectors.joining(",")) + ")", args);
    }
}
