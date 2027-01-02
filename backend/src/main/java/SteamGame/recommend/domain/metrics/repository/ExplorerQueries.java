package SteamGame.recommend.domain.metrics.repository;

import SteamGame.recommend.domain.game.MainPool;
import SteamGame.recommend.domain.ops.AiOutcome;
import SteamGame.recommend.domain.metrics.DashboardRange.Bounds;
import SteamGame.recommend.domain.metrics.dto.MetricsExplorerDTO.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class ExplorerQueries {
    private final JdbcTemplate jdbc;

    public ExplorerQueries(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // 오늘 카드의 추이선은 선택 기간이 짧아도 최근 7일을 쓴다
    public List<Daily> daily(Bounds bounds) {
        var weekStart = bounds.toDate().minusDays(6).atStartOfDay(bounds.to().getOffset()).toOffsetDateTime();
        var start = bounds.from().isBefore(weekStart) ? bounds.from() : weekStart;
        return jdbc.query("""
                WITH period AS (SELECT ?::timestamptz AS lo, ?::timestamptz AS hi),
                days AS (
                    SELECT (?::date - n) AS day FROM generate_series(0, ?::date - ?::date) AS n
                ), visits AS (
                    SELECT (created_at AT TIME ZONE 'Asia/Seoul')::date AS day,
                           count(DISTINCT client_id) FILTER (WHERE event_type = 'LANDING_VISIT') AS visitors,
                           count(DISTINCT client_id) FILTER (WHERE event_type IN ('TEST_COMPLETE','LIBRARY_COMPLETE')) AS done
                    FROM funnel_event, period WHERE created_at >= lo AND created_at < hi GROUP BY 1
                ), impressions AS (
                    SELECT (created_at AT TIME ZONE 'Asia/Seoul')::date AS day, count(*) AS shown
                    FROM recommendation_impression, period WHERE created_at >= lo AND created_at < hi GROUP BY 1
                ), ai AS (
                    SELECT (hour AT TIME ZONE 'Asia/Seoul')::date AS day, sum(calls) AS calls
                    FROM api_usage, period WHERE hour >= lo AND hour < hi AND provider <> 'cache'
                        AND outcome <> ALL (?) GROUP BY 1
                ), rejects AS (
                    SELECT (hour AT TIME ZONE 'Asia/Seoul')::date AS day, sum(count) AS blocked
                    FROM request_reject, period WHERE hour >= lo AND hour < hi AND status IN (403,429) GROUP BY 1
                ), errors AS (
                    SELECT (hour AT TIME ZONE 'Asia/Seoul')::date AS day, sum(count) AS errors
                    FROM client_error, period WHERE hour >= lo AND hour < hi GROUP BY 1
                )
                SELECT day, visitors, done, shown, calls, blocked, errors.errors
                FROM days LEFT JOIN visits USING(day) LEFT JOIN impressions USING(day)
                    LEFT JOIN ai USING(day) LEFT JOIN rejects USING(day) LEFT JOIN errors USING(day)
                ORDER BY day
                """, (rs, i) -> new Daily(rs.getString(1), rs.getLong(2), rs.getLong(3),
                rs.getLong(4), rs.getLong(5), rs.getLong(6), rs.getLong(7)), start, bounds.to(),
                bounds.toDate(), bounds.toDate(), start.toLocalDate(), AiOutcome.NOT_A_CALL.toArray(String[]::new));
    }

    // 기간 시작 전에 왔던 방문자를 신규로 세지 않도록 최초 방문을 먼저 구한다
    public List<Cohort> cohorts(Bounds bounds) {
        return jdbc.query("""
                WITH visits AS (
                    SELECT DISTINCT client_id, (created_at AT TIME ZONE 'Asia/Seoul')::date AS day
                    FROM funnel_event
                    WHERE event_type = 'LANDING_VISIT' AND client_id IS NOT NULL AND created_at < ?
                ), dated AS (
                    SELECT day, min(day) OVER (PARTITION BY client_id) AS first_day FROM visits
                )
                SELECT first_day, count(*) FILTER (WHERE day = first_day),
                       CASE WHEN first_day + 1 < ? THEN count(*) FILTER (WHERE day = first_day + 1) END,
                       CASE WHEN first_day + 3 < ? THEN count(*) FILTER (WHERE day = first_day + 3) END,
                       CASE WHEN first_day + 7 < ? THEN count(*) FILTER (WHERE day = first_day + 7) END
                FROM dated WHERE first_day >= ? GROUP BY first_day ORDER BY first_day
                """, (rs, i) -> new Cohort(rs.getString(1), rs.getLong(2), rs.getObject(3, Long.class),
                rs.getObject(4, Long.class), rs.getObject(5, Long.class)),
                bounds.to(), bounds.toDate(), bounds.toDate(), bounds.toDate(), bounds.fromDate());
    }

    // 같은 방문에서 기능을 다시 고르면 이후 반응은 첫 선택에 귀속하지 않는다
    public List<Flow> flows(Bounds bounds) {
        return jdbc.query("""
                WITH visits AS (
                    SELECT client_id, id, created_at, event_type, source, ref,
                           count(*) FILTER (WHERE event_type = 'LANDING_VISIT') OVER (
                               PARTITION BY client_id ORDER BY created_at, id) AS visit
                    FROM funnel_event
                    WHERE client_id IS NOT NULL AND created_at >= ? AND created_at < ?
                ), steps AS (
                    SELECT *, count(*) FILTER (WHERE event_type = 'FEATURE_SELECT') OVER (
                        PARTITION BY client_id ORDER BY created_at, id) AS selection
                    FROM visits WHERE visit = 1
                ), paths AS (
                    SELECT client_id, coalesce(max(source), 'unknown') AS origin,
                           coalesce(max(ref) FILTER (WHERE event_type = 'FEATURE_SELECT'), 'UNSELECTED') AS feature,
                           bool_or(event_type = 'TEST_COMPLETE') AS test_done,
                           bool_or(event_type = 'LIBRARY_COMPLETE') AS library_done,
                           bool_or(event_type = 'SHARE_CLICK' AND ref = 'LIBRARY') AS library_share,
                           bool_or(event_type = 'SHARE_CLICK' AND ref <> 'LIBRARY') AS test_share
                    FROM steps WHERE selection = 1 OR event_type = 'LANDING_VISIT' GROUP BY client_id
                )
                SELECT origin, feature,
                       CASE WHEN (feature = 'TASTE' AND test_share) OR (feature = 'LIBRARY' AND library_share)
                                 THEN 'SHARE_CLICK'
                            WHEN feature = 'TASTE' AND test_done THEN 'TEST_COMPLETE'
                            WHEN feature = 'LIBRARY' AND library_done THEN 'LIBRARY_COMPLETE'
                            ELSE 'UNOBSERVED' END AS outcome, count(*)
                FROM paths GROUP BY 1, 2, 3 ORDER BY 1, 2, 3
                """, (rs, i) -> new Flow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4)),
                bounds.from(), bounds.to());
    }

    // 반응에 노출 ID가 없어 다음 동일 게임 노출 전까지의 반응만 한 번씩 센다
    public List<Reaction> matrix(Bounds bounds) {
        return jdbc.query("""
                WITH exposures AS (
                    SELECT id, client_id, appid, context, source, created_at,
                           lead(created_at) OVER (PARTITION BY client_id, appid, context ORDER BY created_at, id) AS next_at
                    FROM recommendation_impression WHERE created_at >= ? AND created_at < ?
                )
                SELECT e.context, coalesce(e.source, 'UNKNOWN'), count(DISTINCT e.id),
                       count(DISTINCT e.id) FILTER (WHERE f.signal = 'UP'),
                       count(DISTINCT e.id) FILTER (WHERE f.signal = 'CLICK')
                FROM exposures e LEFT JOIN recommendation_feedback f
                    ON f.client_id = e.client_id AND f.appid = e.appid AND f.context = e.context
                    AND f.created_at >= e.created_at AND f.created_at < coalesce(e.next_at, ?)
                    AND f.created_at >= ? AND f.created_at < ?
                GROUP BY 1, 2 ORDER BY 1, 2
                """, (rs, i) -> new Reaction(rs.getString(1), rs.getString(2), rs.getLong(3),
                rs.getLong(4), rs.getLong(5)), bounds.from(), bounds.to(), bounds.to(), bounds.from(), bounds.to());
    }

    // 태그 쌍 배치 이후 카탈로그가 바뀔 수 있어 순위만 가져오고 공동 게임 수는 현재 목록에서 센다
    public List<TagPair> tags() {
        return jdbc.query("""
                WITH pairs AS (
                    SELECT tag1, tag2, count FROM tag_cooccurrence ORDER BY count DESC, tag1, tag2 LIMIT 60
                ), strongest AS (
                    SELECT name FROM (
                        SELECT tag1 AS name, count FROM pairs UNION ALL SELECT tag2, count FROM pairs
                    ) endpoints GROUP BY name ORDER BY max(count) DESC, name LIMIT 25
                ), members AS (
                    SELECT t.id, gt.game_id FROM strongest s JOIN tags t ON t.name = s.name
                    JOIN game_tags gt ON gt.tag_id = t.id JOIN games g ON g.id = gt.game_id
                    WHERE g.review_count >= ?
                ), totals AS (
                    SELECT t.id, t.name, count(*) AS games FROM members m
                    JOIN tags t ON t.id = m.id GROUP BY t.id
                ), shared AS (
                    SELECT x.id AS low_id, y.id AS high_id, count(*) AS games
                    FROM members x JOIN members y ON x.game_id = y.game_id AND x.id < y.id
                    GROUP BY x.id, y.id
                )
                SELECT p.tag1, p.tag2, s.games, a.games, b.games FROM pairs p
                JOIN totals a ON a.name = p.tag1 JOIN totals b ON b.name = p.tag2
                JOIN shared s ON s.low_id = least(a.id, b.id) AND s.high_id = greatest(a.id, b.id)
                ORDER BY s.games DESC, p.tag1, p.tag2
                """, (rs, i) -> new TagPair(rs.getString(1), rs.getString(2), rs.getLong(3),
                rs.getLong(4), rs.getLong(5)), MainPool.MIN_REVIEWS);
    }

    public Catalog catalog() {
        return jdbc.queryForObject("""
                WITH pool AS (
                    SELECT g.review_count >= ? AS is_main, g.embedding IS NOT NULL AS gemini,
                           g.tag_embedding IS NOT NULL AS gnn, te.appid IS NOT NULL AS bge,
                           EXISTS (SELECT 1 FROM game_tags gt WHERE gt.game_id = g.id) AS tagged
                    FROM games g LEFT JOIN game_text_embeddings te ON te.appid = g.appid AND te.model = 'bge-m3'
                    WHERE NOT g.non_game AND g.review_count >= ?
                )
                SELECT count(*) FILTER (WHERE is_main), count(*) FILTER (WHERE NOT is_main),
                       count(*) FILTER (WHERE is_main AND gemini), count(*) FILTER (WHERE is_main AND tagged),
                       count(*) FILTER (WHERE is_main AND tagged AND gnn), count(*) FILTER (WHERE bge)
                FROM pool
                """, (rs, i) -> new Catalog(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                rs.getLong(4), rs.getLong(5), rs.getLong(6)), MainPool.MIN_REVIEWS, MainPool.INDIE_MIN_REVIEWS);
    }
}
