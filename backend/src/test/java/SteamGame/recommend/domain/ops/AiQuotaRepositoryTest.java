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
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
// 스레드마다 커밋해야 해서 테스트 트랜잭션은 끈다
@Import({DashboardQueries.class, StatusQueries.class, OpsRepository.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AiQuotaRepositoryTest extends PostgresTestBase {

    static final LocalDate DAY = LocalDate.of(2026, 12, 8);

    @Autowired JdbcTemplate jdbc;
    AiQuotaRepository quota;

    @BeforeEach
    void setUp() {
        quota = new AiQuotaRepository(jdbc);
        clean();
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM ai_daily_quota");
    }

    @Test
    void reservesUntilLimit() {
        assertThat(quota.tryReserve("claude", DAY, 2)).isTrue();
        assertThat(quota.tryReserve("claude", DAY, 2)).isTrue();
        assertThat(quota.tryReserve("claude", DAY, 2)).isFalse();
    }

    @Test
    void newDayStartsAgain() {
        assertThat(quota.tryReserve("claude", DAY, 1)).isTrue();
        assertThat(quota.tryReserve("claude", DAY, 1)).isFalse();

        assertThat(quota.tryReserve("claude", DAY.plusDays(1), 1)).isTrue();
    }

    @Test
    void providersAreCountedSeparately() {
        assertThat(quota.tryReserve("claude", DAY, 1)).isTrue();
        assertThat(quota.tryReserve("other", DAY, 1)).isTrue();
    }

    @Test
    void nonPositiveLimitNeverReserves() {
        // 한도를 정하지 않았으면 유료 호출을 하지 않는다
        assertThat(quota.tryReserve("claude", DAY, 0)).isFalse();
        assertThat(quota.tryReserve("claude", DAY, -1)).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_daily_quota", Integer.class)).isZero();
    }

    @Test
    void concurrentReservationsNeverExceedLimit() throws Exception {
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return quota.tryReserve("claude", DAY, 5);
                }));
            }
            start.countDown();
            int reserved = 0;
            for (Future<Boolean> r : results) {
                if (r.get()) {
                    reserved++;
                }
            }

            assertThat(reserved).isEqualTo(5);
            assertThat(jdbc.queryForObject(
                    "SELECT used FROM ai_daily_quota WHERE day = ? AND provider = 'claude'", Integer.class, DAY))
                    .isEqualTo(5);
        } finally {
            pool.shutdownNow();
        }
    }
}
