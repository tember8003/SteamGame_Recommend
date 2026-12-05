package SteamGame.recommend.infra.utils;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LogMasksTest {

    @Test
    void masksAllButLast4() {
        assertThat(LogMasks.steamId("76561198000001234")).isEqualTo("***1234");
    }

    // 프로필 주소에는 사용자가 정한 별칭이 들어 있어 원문이 남으면 안 된다
    @Test
    void masksProfileUrl() {
        assertThat(LogMasks.steamId("https://steamcommunity.com/id/myvanity"))
                .isEqualTo("***nity")
                .doesNotContain("myvanity");
    }

    @Test
    void shortOrBlank() {
        assertThat(LogMasks.steamId("abc")).isEqualTo("***");
        assertThat(LogMasks.steamId("  ")).isEqualTo("***");
    }

    @Test
    void nullSafe() {
        assertThat(LogMasks.steamId(null)).isEqualTo("null");
    }
}
