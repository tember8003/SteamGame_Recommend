package SteamGame.recommend.domain.ops;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// 운영 지표 세 표(api_usage, request_reject, client_error)와 유입 집계 SQL
// 쓰기는 한 시간 칸에 1 을 더하는 upsert 라 같은 칸을 여러 스레드가 동시에 써도 숫자가 빠지지 않는다
// 기간은 from 포함 to 미포함, 칸 시각(hour)은 칸의 시작 시각이다
@Repository
public class OpsRepository {

    // AI 사용량에서 실제 외부 호출이 아닌 항목, 캐시 적중 기록이 이 이름으로 들어온다
    public static final String CACHE_PROVIDER = "cache";

    private final JdbcTemplate jdbc;

    public OpsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record AiRow(String provider, String purpose, String outcome, long calls, long units) {
    }

    public record RejectRow(String route, int status, long today, long week) {
    }

    public record ClientErrorRow(String kind, String page, String message, long count, Instant lastHour) {
    }

    public record SourceCount(String source, long visitors) {
    }

    private static Timestamp ts(Instant t) {
        return Timestamp.from(t);
    }

    public void addAiUsage(Instant at, String provider, String purpose, String outcome, long units) {
        jdbc.update("""
                INSERT INTO api_usage (hour, provider, purpose, outcome, calls, units)
                VALUES (date_trunc('hour', ?::timestamptz), ?, ?, ?, 1, ?)
                ON CONFLICT (hour, provider, purpose, outcome)
                DO UPDATE SET calls = api_usage.calls + 1, units = api_usage.units + EXCLUDED.units
                """, ts(at), provider, purpose, outcome, units);
    }

    public void addReject(Instant at, String route, int status) {
        jdbc.update("""
                INSERT INTO request_reject (hour, route, status, count)
                VALUES (date_trunc('hour', ?::timestamptz), ?, ?, 1)
                ON CONFLICT (hour, route, status) DO UPDATE SET count = request_reject.count + 1
                """, ts(at), route, status);
    }

    public void addClientError(Instant at, String kind, String page, String message) {
        jdbc.update("""
                INSERT INTO client_error (hour, kind, page, message, count)
                VALUES (date_trunc('hour', ?::timestamptz), ?, ?, ?, 1)
                ON CONFLICT (hour, kind, page, message) DO UPDATE SET count = client_error.count + 1
                """, ts(at), kind, page, message);
    }

    // from 이후 칸을 제공자, 용도, 결과별로 더한다
    public List<AiRow> aiRows(Instant from) {
        return jdbc.query("""
                SELECT provider, purpose, outcome, SUM(calls) AS calls, SUM(units) AS units
                FROM api_usage WHERE hour >= ?
                GROUP BY provider, purpose, outcome
                ORDER BY provider, purpose, outcome
                """, (rs, i) -> new AiRow(rs.getString("provider"), rs.getString("purpose"), rs.getString("outcome"),
                rs.getLong("calls"), rs.getLong("units")), ts(from));
    }

    // 한도 판정용 제공자별 호출 수, 캐시 기록은 외부 호출이 아니라 뺀다
    public Map<String, Long> aiCallsByProvider(Instant from) {
        Map<String, Long> out = new LinkedHashMap<>();
        jdbc.query("""
                SELECT provider, SUM(calls) AS calls FROM api_usage
                WHERE hour >= ? AND provider <> ? AND outcome <> ALL (?) GROUP BY provider ORDER BY provider
                """, (org.springframework.jdbc.core.RowCallbackHandler) rs ->
                out.put(rs.getString("provider"), rs.getLong("calls")), ts(from), CACHE_PROVIDER, notACallArray());
        return out;
    }

    public long aiCalls(Instant from, Instant to) {
        Long n = jdbc.queryForObject("""
                        SELECT COALESCE(SUM(calls), 0) FROM api_usage
                        WHERE hour >= ? AND hour < ? AND provider <> ? AND outcome <> ALL (?)
                        """,
                Long.class, ts(from), ts(to), CACHE_PROVIDER, notACallArray());
        return n == null ? 0 : n;
    }

    private String[] notACallArray() {
        return AiOutcome.NOT_A_CALL.toArray(new String[0]);
    }

    // 경로와 상태별로 오늘과 7일 거부 수, 7일 수가 많은 순
    public List<RejectRow> rejectRows(Instant todayFrom, Instant weekFrom, int limit) {
        return jdbc.query("""
                SELECT route, status, COALESCE(SUM(count) FILTER (WHERE hour >= ?), 0) AS today, SUM(count) AS week
                FROM request_reject WHERE hour >= ?
                GROUP BY route, status ORDER BY week DESC, route, status LIMIT ?
                """, (rs, i) -> new RejectRow(rs.getString("route"), rs.getInt("status"), rs.getLong("today"),
                rs.getLong("week")), ts(todayFrom), ts(weekFrom), limit);
    }

    // 남용 판정은 차단성 거부(403, 429)만 센다, 400 은 입력 실수가 섞여 있다
    public long blockedRequests(Instant from, Instant to) {
        Long n = jdbc.queryForObject("SELECT COALESCE(SUM(count), 0) FROM request_reject"
                + " WHERE hour >= ? AND hour < ? AND status IN (403, 429)", Long.class, ts(from), ts(to));
        return n == null ? 0 : n;
    }

    public List<ClientErrorRow> clientErrorRows(Instant from, int limit) {
        return jdbc.query("""
                SELECT kind, page, message, SUM(count) AS c, MAX(hour) AS last_hour
                FROM client_error WHERE hour >= ?
                GROUP BY kind, page, message ORDER BY c DESC, last_hour DESC LIMIT ?
                """, (rs, i) -> new ClientErrorRow(rs.getString("kind"), rs.getString("page"), rs.getString("message"),
                rs.getLong("c"), rs.getTimestamp("last_hour").toInstant()), ts(from), limit);
    }

    public long clientErrors(Instant from, Instant to) {
        Long n = jdbc.queryForObject("SELECT COALESCE(SUM(count), 0) FROM client_error WHERE hour >= ? AND hour < ?",
                Long.class, ts(from), ts(to));
        return n == null ? 0 : n;
    }

    // 신호등의 방문과 완료는 대시보드 퍼널과 같은 기준(사람 수)으로 센다
    public long visitors(Instant from, Instant to) {
        Long n = jdbc.queryForObject("SELECT COUNT(DISTINCT client_id) FROM funnel_event"
                + " WHERE event_type = 'LANDING_VISIT' AND created_at >= ? AND created_at < ?", Long.class, ts(from), ts(to));
        return n == null ? 0 : n;
    }

    public long completers(Instant from, Instant to) {
        Long n = jdbc.queryForObject("SELECT COUNT(DISTINCT client_id) FROM funnel_event"
                + " WHERE event_type IN ('TEST_COMPLETE', 'LIBRARY_COMPLETE') AND created_at >= ? AND created_at < ?",
                Long.class, ts(from), ts(to));
        return n == null ? 0 : n;
    }

    // 유입원별 방문자 수, 기록 전 방문은 unknown 으로 묶는다
    public List<SourceCount> visitorsBySource(Instant from, Instant to) {
        return jdbc.query("""
                SELECT COALESCE(source, 'unknown') AS src, COUNT(DISTINCT client_id) AS v
                FROM funnel_event
                WHERE event_type = 'LANDING_VISIT' AND created_at >= ? AND created_at < ?
                GROUP BY src ORDER BY v DESC, src
                """, (rs, i) -> new SourceCount(rs.getString("src"), rs.getLong("v")), ts(from), ts(to));
    }
}
