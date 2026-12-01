package SteamGame.recommend.domain.recommendation.service;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryCacheServiceTest {

    private final InMemoryCacheService cache = new InMemoryCacheService(new ObjectMapper());

    @Test
    void cleanupExpiredCache_removesExpiredEntries() throws InterruptedException {
        cache.set("k", "v", Duration.ofMillis(1));
        Thread.sleep(5);

        cache.cleanupExpiredCache(); // @Scheduled 로 도는 메서드를 직접 호출함

        assertThat(cache.hasKey("k")).isFalse();
    }

    @Test
    void cleanupExpiredCache_keepsLiveEntries() {
        cache.set("k", "v", Duration.ofMinutes(10));

        cache.cleanupExpiredCache();

        assertThat(cache.get("k")).isEqualTo("v");
    }

    // 상한에 닿으면 만료된 것부터 치우고, 그래도 차 있으면 가장 먼저 만료될 항목을 내보내고 새 값을 넣는다
    @Test
    void store_atCapacity_evictsExpiredThenSoonestExpiring() throws InterruptedException {
        InMemoryCacheService small = new InMemoryCacheService(new ObjectMapper(), 2);
        small.set("expired", "x", Duration.ofMillis(1));
        small.set("long", "x", Duration.ofHours(2));
        Thread.sleep(5);

        small.set("new1", "x", Duration.ofHours(1));
        assertThat(small.hasKey("expired")).isFalse();
        assertThat(small.get("long")).isEqualTo("x");

        small.set("new2", "x", Duration.ofHours(3));
        assertThat(small.get("new1")).isNull();
        assertThat(small.get("long")).isEqualTo("x");
        assertThat(small.get("new2")).isEqualTo("x");
    }

    // 이미 있는 키를 덮어쓸 때는 아무것도 내보내지 않는다
    @Test
    void store_overwriteAtCapacity_evictsNothing() {
        InMemoryCacheService small = new InMemoryCacheService(new ObjectMapper(), 2);
        small.set("a", "1", Duration.ofHours(1));
        small.set("b", "1", Duration.ofHours(2));

        small.set("a", "2", Duration.ofHours(1));

        assertThat(small.get("a")).isEqualTo("2");
        assertThat(small.get("b")).isEqualTo("1");
    }
}
