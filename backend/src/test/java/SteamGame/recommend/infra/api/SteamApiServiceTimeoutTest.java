package SteamGame.recommend.infra.api;

import SteamGame.recommend.exception.SteamApiException;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

// Steam 이 응답 없이 멈추면 서킷은 끝난 호출만 세서 열리지 않고 요청 스레드가 무한정 묶이므로, 시간 제한 뒤 실패로 끝나야 한다
class SteamApiServiceTimeoutTest {

    private static final String STEAM_ID = "76561198000001234";

    // 응답을 영원히 보내지 않는 Steam
    private final SteamApiService service = new SteamApiService(
            WebClient.builder().exchangeFunction(request -> Mono.never()), "test-key", JsonMapper.builder().build(), 1);

    @Test
    void stalledSteam_failsAfterTimeout() {
        List<ThrowingCallable> calls = List.of(
                () -> service.getOwnedGameIds(STEAM_ID),
                () -> service.getRecentPlayedGameIds(STEAM_ID),
                () -> service.getDetailedPlaytimes(STEAM_ID),
                () -> service.getPlayerStats(STEAM_ID));

        for (ThrowingCallable call : calls) {
            assertTimeoutPreemptively(Duration.ofSeconds(3),
                    () -> assertThatThrownBy(call).isInstanceOf(SteamApiException.class));
        }
    }
}
