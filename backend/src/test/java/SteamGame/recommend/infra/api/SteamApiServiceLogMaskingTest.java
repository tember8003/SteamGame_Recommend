package SteamGame.recommend.infra.api;

import SteamGame.recommend.exception.SteamApiException;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 로그가 Loki 에 14일 남으므로 Steam ID 원문과 닉네임이 SteamApiService 로그에 찍히지 않는지 본다
class SteamApiServiceLogMaskingTest {

    private static final String STEAM_ID = "76561198000001234";
    private static final String NICKNAME = "NickSecret";

    private static final String GAMES_BODY =
            "{\"response\":{\"game_count\":1,\"games\":[{\"appid\":10,\"playtime_forever\":120,\"playtime_2weeks\":30}]}}";
    private static final String PLAYERS_BODY =
            "{\"response\":{\"players\":[{\"personaname\":\"" + NICKNAME + "\",\"timecreated\":1500000000}]}}";

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final Logger serviceLogger = (Logger) LoggerFactory.getLogger(SteamApiService.class);

    // @Retry 와 @CircuitBreaker 는 프록시가 없어 동작하지 않으므로 메서드 본문의 로그만 남는다
    private final SteamApiService service = new SteamApiService(
            WebClient.builder().exchangeFunction(exchange()), "test-key", JsonMapper.builder().build(), 5);

    @BeforeEach
    void attachAppender() {
        logs.start();
        serviceLogger.addAppender(logs);
    }

    @AfterEach
    void detachAppender() {
        serviceLogger.detachAppender(logs);
    }

    private static ExchangeFunction exchange() {
        return request -> {
            String body = request.url().getPath().contains("GetPlayerSummaries") ? PLAYERS_BODY : GAMES_BODY;
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .body(body).build());
        };
    }

    private List<String> messages() {
        return logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    void successLogs_maskSteamIdAndDropNickname() {
        service.getOwnedGameIds(STEAM_ID);
        service.getPlayerStats(STEAM_ID);
        service.getRecentPlayedGameIds(STEAM_ID);
        service.getDetailedPlaytimes(STEAM_ID);

        assertThat(messages()).isNotEmpty()
                .allSatisfy(message -> assertThat(message).doesNotContain(STEAM_ID).doesNotContain(NICKNAME))
                .anySatisfy(message -> assertThat(message).contains("***1234"));
    }

    // 형식이 틀린 입력은 프로필 주소일 수 있어 오류 로그에서도 별칭이 보이면 안 된다
    @Test
    void errorLogs_maskRawInput() {
        String profileUrl = "https://steamcommunity.com/id/myvanity";

        assertThatThrownBy(() -> service.getOwnedGameIds(profileUrl)).isInstanceOf(SteamApiException.class);

        assertThat(messages()).isNotEmpty()
                .allSatisfy(message -> assertThat(message).doesNotContain("myvanity"))
                .anySatisfy(message -> assertThat(message).contains("***nity"));
    }
}
