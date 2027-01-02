package SteamGame.recommend.domain.metrics;

import SteamGame.recommend.domain.metrics.repository.DashboardQueries;
import SteamGame.recommend.domain.metrics.repository.StatusQueries;
import SteamGame.recommend.support.PostgresTestBase;
import SteamGame.recommend.domain.metrics.repository.ExplorerQueries;
import SteamGame.recommend.domain.metrics.repository.GameExplorerQueries;
import SteamGame.recommend.domain.metrics.service.MetricsExplorerService;
import SteamGame.recommend.domain.metrics.dto.MetricsExplorerDTO.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

// StatusQueriesTest 와 애너테이션을 똑같이 둬 테스트 컨텍스트와 연결 풀을 함께 쓴다, 달라지면 컨텍스트가 하나 더 생겨 공유 테스트 DB의 연결 한도를 넘음
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({DashboardQueries.class, StatusQueries.class, SteamGame.recommend.domain.ops.OpsRepository.class})
class ExplorerQueriesTest extends PostgresTestBase {

    @Autowired JdbcTemplate jdbc;
    @Autowired DashboardQueries queries;

    private MetricsExplorerService service;

    @BeforeEach
    void setup() {
        jdbc.execute("SET LOCAL TIME ZONE 'UTC'");
        jdbc.update("DELETE FROM funnel_event");
        jdbc.update("DELETE FROM recommendation_feedback");
        jdbc.update("DELETE FROM recommendation_impression");
        Clock clock = Clock.fixed(OffsetDateTime.parse("2027-01-10T12:00:00+09:00").toInstant(), DashboardRange.ZONE);
        service = new MetricsExplorerService(new ExplorerQueries(jdbc), queries, clock);
    }

    @Test
    void dailyIncludesSevenKoreanDaysForSparksAndExcludesCache() {
        jdbc.update("DELETE FROM api_usage");
        jdbc.update("""
                INSERT INTO api_usage(hour,provider,purpose,outcome,calls,units) VALUES
                ('2027-01-09 15:00Z','groq','tags','ok',3,0),
                ('2027-01-09 15:00Z','cache','tags','hit',5,0)
                """);
        jdbc.update("INSERT INTO recommendation_impression(client_id,appid,context,created_at) "
                + "VALUES ('a',1,'INPUT','2027-01-09 14:59Z')");
        var days = service.explorer(DashboardRange.TODAY).daily();
        assertThat(days).hasSize(7);
        assertThat(days.get(5).impressions()).isEqualTo(1);
        assertThat(days.get(6).aiCalls()).isEqualTo(3);
        assertThat(days.get(6).impressions()).isZero();
    }

    @Test
    void cohortsUseFirstEverKoreanDateAndOnlyClosedDays() {
        jdbc.update("""
                INSERT INTO funnel_event(client_id,event_type,created_at) VALUES
                ('old','LANDING_VISIT','2027-01-02 01:00Z'), ('old','LANDING_VISIT','2027-01-09 01:00Z'),
                ('old','LANDING_VISIT','2027-01-03 14:59Z'), ('old','LANDING_VISIT','2027-01-04 01:00Z'),
                ('a','LANDING_VISIT','2027-01-03 15:00Z'), ('a','LANDING_VISIT','2027-01-04 15:00Z'),
                ('a','LANDING_VISIT','2027-01-05 01:00Z'), (null,'LANDING_VISIT','2027-01-05 01:00Z'),
                ('b','LANDING_VISIT','2027-01-09 01:00Z')
                """);
        assertThat(service.explorer(DashboardRange.D7).cohorts()).containsExactly(
                new Cohort("2027-01-04", 1, 1L, 0L, null), new Cohort("2027-01-09", 1, null, null, null));
        assertThat(service.explorer(DashboardRange.ALL).cohorts()).hasSize(3)
                .contains(new Cohort("2027-01-02", 1, 1L, 0L, 1L));
        assertThat(service.explorer(DashboardRange.TODAY).cohorts()).isEmpty();
    }

    @Test
    void flowStopsAtNextVisitOrSelection() {
        jdbc.update("""
                INSERT INTO funnel_event(client_id,event_type,ref,source,created_at) VALUES
                ('a','LANDING_VISIT',null,'google','2027-01-05 01:00Z'),
                ('a','FEATURE_SELECT','TASTE',null,'2027-01-05 01:01Z'),
                ('a','TEST_COMPLETE','ABC',null,'2027-01-05 01:02Z'),
                ('b','LANDING_VISIT',null,null,'2027-01-05 01:00Z'),
                ('b','FEATURE_SELECT','SIMILAR',null,'2027-01-05 01:01Z'),
                ('b','FEATURE_SELECT','TASTE',null,'2027-01-05 01:02Z'),
                ('b','TEST_COMPLETE','ABC',null,'2027-01-05 01:03Z'),
                ('c','LANDING_VISIT',null,null,'2027-01-05 01:00Z'),
                ('c','LANDING_VISIT',null,null,'2027-01-05 02:00Z'),
                ('c','FEATURE_SELECT','TASTE',null,'2027-01-05 02:01Z')
                """);
        assertThat(service.explorer(DashboardRange.D7).flows()).containsExactlyInAnyOrder(
                new Flow("google", "TASTE", "TEST_COMPLETE", 1),
                new Flow("unknown", "SIMILAR", "UNOBSERVED", 1),
                new Flow("unknown", "UNSELECTED", "UNOBSERVED", 1));
    }

    @Test
    void shareSupersedesCompletionOnlyForMatchingFeature() {
        jdbc.update("""
                INSERT INTO funnel_event(client_id,event_type,ref,channel,created_at) VALUES
                ('a','LANDING_VISIT',null,null,'2027-01-05 01:00Z'),
                ('a','FEATURE_SELECT','TASTE',null,'2027-01-05 01:01Z'),
                ('a','TEST_COMPLETE','GMHS',null,'2027-01-05 01:02Z'),
                ('a','SHARE_CLICK','GMHS','LINK','2027-01-05 01:03Z'),
                ('b','LANDING_VISIT',null,null,'2027-01-05 01:00Z'),
                ('b','FEATURE_SELECT','LIBRARY',null,'2027-01-05 01:01Z'),
                ('b','SHARE_CLICK','GMHS','LINK','2027-01-05 01:03Z')
                """);
        assertThat(service.explorer(DashboardRange.D30).flows()).containsExactlyInAnyOrder(
                new Flow("unknown", "TASTE", "SHARE_CLICK", 1),
                new Flow("unknown", "LIBRARY", "UNOBSERVED", 1));
    }

    @Test
    void reactionsCountOnceAgainstLatestMatchingExposure() {
        jdbc.update("""
                INSERT INTO recommendation_impression(client_id,appid,context,source,created_at) VALUES
                ('a',1,'SIMILAR','TAG','2027-01-05 00:00Z'), ('a',1,'SIMILAR','GNN','2027-01-05 01:00Z'),
                ('a',1,'INPUT',null,'2027-01-05 01:01Z')
                """);
        jdbc.update("""
                INSERT INTO recommendation_feedback(client_id,appid,context,signal,created_at) VALUES
                ('a',1,'SIMILAR','UP','2027-01-05 02:00Z'), ('a',1,'SIMILAR','UP','2027-01-05 03:00Z'),
                ('a',1,'SIMILAR','CLICK','2027-01-05 02:00Z'), ('a',1,'SIMILAR','CLICK','2027-01-04 01:00Z')
                """);
        assertThat(service.explorer(DashboardRange.D7).matrix()).containsExactlyInAnyOrder(
                new Reaction("SIMILAR", "TAG", 1, 0, 0), new Reaction("SIMILAR", "GNN", 1, 1, 1),
                new Reaction("INPUT", "UNKNOWN", 1, 0, 0));
    }

    @Test
    void catalogAndTagsUseReviewThresholdsEvenWithoutEvents() {
        jdbc.update("DELETE FROM games");
        jdbc.update("DELETE FROM tag_cooccurrence");
        jdbc.update("INSERT INTO games(appid,name,review_count) VALUES (1,'A',50),(2,'B',49),(3,'C',3),(4,'D',2)");
        jdbc.update("INSERT INTO tags(name) VALUES ('x1'),('x2') ON CONFLICT DO NOTHING");
        jdbc.update("INSERT INTO game_tags SELECT g.id,t.id,1 FROM games g CROSS JOIN tags t WHERE t.name IN ('x1','x2')");
        jdbc.update("INSERT INTO tag_cooccurrence VALUES ('x1','x2',4)");
        var result = service.explorer(DashboardRange.ALL);
        assertThat(result.catalog()).isEqualTo(new Catalog(1, 2, 0, 1, 0, 0));
        assertThat(result.tags()).containsExactly(new TagPair("x1", "x2", 1, 1, 1));
        assertThat(result.flows()).isEmpty();
    }

    @Test
    void gameInspectionUsesStoredVectorsAndLeavesUsageUntouched() {
        jdbc.update("DELETE FROM games");
        jdbc.update("DELETE FROM api_usage");
        jdbc.update("DELETE FROM request_reject");
        jdbc.update("DELETE FROM client_error");
        jdbc.update("""
                INSERT INTO games(appid,name,review_count,embedding,tag_embedding)
                SELECT n, 'Game ' || n, CASE WHEN n=4 THEN 49 ELSE 50 END,
                       array_fill(1::real, ARRAY[768])::vector, array_fill(1::real, ARRAY[320])::vector
                FROM generate_series(1,5) n
                """);
        jdbc.update("UPDATE games SET catalog_stale=true WHERE appid=3");
        jdbc.update("UPDATE games SET non_game=true WHERE appid=5");
        jdbc.update("INSERT INTO game_text_embeddings SELECT appid,array_fill(1::real, ARRAY[1024])::vector,'bge-m3',now() FROM games");
        jdbc.update("INSERT INTO tags(name) VALUES ('ExplorerTag')");
        jdbc.update("INSERT INTO game_tags SELECT g.id,t.id,1 FROM games g CROSS JOIN tags t WHERE t.name='ExplorerTag'");
        GameExplorerQueries games = new GameExplorerQueries(jdbc);
        assertThat(games.search("Game")).hasSize(2);
        assertThat(games.search("1")).extracting(g -> g.appid()).containsExactly(1L);
        assertThat(games.search("%")).isEmpty();
        var result = games.compare(1);
        assertThat(result.engines()).hasSize(3).allSatisfy(engine -> {
            assertThat(engine.available()).isTrue();
            assertThat(engine.games()).hasSize(1);
            assertThat(engine.games().getFirst().appid()).isEqualTo(2L);
            assertThat(engine.games().getFirst().commonTags()).containsExactly("ExplorerTag");
            assertThat(engine.games().getFirst().similarity()).isCloseTo(1.0, org.assertj.core.data.Offset.offset(0.0001));
        });
        assertThat(games.relationship(1, 2).commonTags()).containsExactly("ExplorerTag");
        jdbc.update("DELETE FROM game_text_embeddings WHERE appid=1");
        assertThat(games.compare(1).engines().getLast().available()).isFalse();
        for (String table : java.util.List.of("recommendation_impression", "recommendation_feedback",
                "funnel_event", "api_usage", "request_reject", "client_error")) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class)).isZero();
        }
    }
}
