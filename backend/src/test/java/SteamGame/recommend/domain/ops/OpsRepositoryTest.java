package SteamGame.recommend.domain.ops;

import SteamGame.recommend.domain.metrics.repository.DashboardQueries;
import SteamGame.recommend.domain.metrics.repository.StatusQueries;
import SteamGame.recommend.support.PostgresTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
// 지표 SQL 테스트들과 애너테이션을 똑같이 둬 컨텍스트와 연결 풀을 함께 쓴다, 다르면 컨텍스트가 늘어 테스트 DB 연결 한도를 넘음
@Import({DashboardQueries.class, StatusQueries.class, OpsRepository.class})
class OpsRepositoryTest extends PostgresTestBase {

    @Autowired JdbcTemplate jdbc;
    @Autowired OpsRepository repo;

    static final Instant H10 = Instant.parse("2026-12-02T10:00:00Z");

    @BeforeEach
    @AfterEach
    void clean() {
        jdbc.execute("SET TIME ZONE 'UTC'");
        jdbc.update("DELETE FROM api_usage");
        jdbc.update("DELETE FROM request_reject");
        jdbc.update("DELETE FROM client_error");
        jdbc.update("DELETE FROM funnel_event");
    }

    // 같은 시간 칸의 같은 조합은 한 줄에 더해지고 칸은 시간 시작으로 잘린다
    @Test
    void aiUsage_upsertsPerHour_andCacheIsNotACall() {
        repo.addAiUsage(H10.plusSeconds(60), "groq", "tags", "ok", 100);
        repo.addAiUsage(H10.plusSeconds(3000), "groq", "tags", "ok", 50);
        repo.addAiUsage(H10.plusSeconds(3700), "groq", "tags", "rate_limited", 0);
        repo.addAiUsage(H10, OpsRepository.CACHE_PROVIDER, "constraints", "hit", 0);

        assertThat(repo.aiRows(H10)).containsExactly(
                new OpsRepository.AiRow("cache", "constraints", "hit", 1, 0),
                new OpsRepository.AiRow("groq", "tags", "ok", 2, 150),
                new OpsRepository.AiRow("groq", "tags", "rate_limited", 1, 0));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM api_usage WHERE provider = 'groq'", Integer.class)).isEqualTo(2);
        assertThat(repo.aiCallsByProvider(H10)).containsExactly(java.util.Map.entry("groq", 3L));
        assertThat(repo.aiCalls(H10, H10.plusSeconds(3600))).isEqualTo(2);
    }

    // 요청을 보내지 않았거나 이미 센 호출을 다시 남긴 기록은 한도 판정과 호출 수에 넣지 않는다
    @Test
    void aiCalls_excludeOutcomesThatAreNotCalls() {
        repo.addAiUsage(H10, "groq", "tags", "ok", 100);
        repo.addAiUsage(H10, "groq", "tags", "invalid", 0);
        repo.addAiUsage(H10, "groq", "tags", "unusable", 0);
        repo.addAiUsage(H10, "groq", "tags", "circuit_open", 0);
        repo.addAiUsage(H10, "claude", "tags", "busy", 0);
        repo.addAiUsage(H10, "claude", "tags", "quota", 0);
        repo.addAiUsage(H10, "claude", "tags", "quota_error", 0);
        repo.addAiUsage(H10, "claude", "tags", "ok", 1850);

        assertThat(repo.aiCallsByProvider(H10)).containsExactly(
                java.util.Map.entry("claude", 1L), java.util.Map.entry("groq", 2L));
        assertThat(repo.aiCalls(H10, H10.plusSeconds(3600))).isEqualTo(3);
    }

    @Test
    void rejects_todayAndWeek_andBlockedCountsOnly403And429() {
        repo.addReject(H10.minusSeconds(86400 * 2), "/api/recommend/input", 429);
        repo.addReject(H10, "/api/recommend/input", 429);
        repo.addReject(H10, "/api/recommend/match", 400);
        repo.addReject(H10, "/api/events", 403);

        assertThat(repo.rejectRows(H10, H10.minusSeconds(86400 * 7), 10)).first()
                .isEqualTo(new OpsRepository.RejectRow("/api/recommend/input", 429, 1, 2));
        assertThat(repo.blockedRequests(H10, H10.plusSeconds(3600))).isEqualTo(2);
    }

    @Test
    void clientErrors_groupedByMessage() {
        repo.addClientError(H10, "JS", "/steam", "TypeError: x");
        repo.addClientError(H10.plusSeconds(4000), "JS", "/steam", "TypeError: x");
        repo.addClientError(H10, "CSP", "/", "img-src https://cdn.example");

        assertThat(repo.clientErrorRows(H10, 10)).first()
                .extracting(OpsRepository.ClientErrorRow::message, OpsRepository.ClientErrorRow::count)
                .containsExactly("TypeError: x", 2L);
        assertThat(repo.clientErrors(H10, H10.plusSeconds(3600))).isEqualTo(2);
    }

    // 유입원이 없던 방문은 unknown 으로 묶고 사람 수로 센다
    @Test
    void visitorsBySource_distinctPeople() {
        jdbc.update("INSERT INTO funnel_event (client_id, event_type, source, created_at) VALUES ('a','LANDING_VISIT','reddit', ?)", java.sql.Timestamp.from(H10));
        jdbc.update("INSERT INTO funnel_event (client_id, event_type, source, created_at) VALUES ('a','LANDING_VISIT','reddit', ?)", java.sql.Timestamp.from(H10));
        jdbc.update("INSERT INTO funnel_event (client_id, event_type, created_at) VALUES ('b','LANDING_VISIT', ?)", java.sql.Timestamp.from(H10));
        jdbc.update("INSERT INTO funnel_event (client_id, event_type, created_at) VALUES ('a','TEST_COMPLETE', ?)", java.sql.Timestamp.from(H10));

        assertThat(repo.visitorsBySource(H10, H10.plusSeconds(60))).containsExactly(
                new OpsRepository.SourceCount("reddit", 1), new OpsRepository.SourceCount("unknown", 1));
        assertThat(repo.visitors(H10, H10.plusSeconds(60))).isEqualTo(2);
        assertThat(repo.completers(H10, H10.plusSeconds(60))).isEqualTo(1);
    }

    // 유입원은 첫 방문에만 붙을 수 있다, 제약 위반이 테스트 트랜잭션을 깨므로 이 테스트만 트랜잭션 밖에서 돈다
    @Test
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void inflowColumnsOnlyOnLandingVisit() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO funnel_event (client_id, event_type, ref, source) VALUES ('a','FEATURE_SELECT','TASTE','reddit')"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
}
