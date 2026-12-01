package SteamGame.recommend.domain.ops;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ClientErrorServiceTest {

    // 언어 접두어, 쿼리, 숫자와 긴 토큰 마디를 지워 같은 화면의 오류가 한 줄로 모이게 한다
    @Test
    void normalizePage_dropsLocaleQueryAndIds() {
        assertThat(ClientErrorService.normalizePage("/ko/steam/match?q=cozy#top")).isEqualTo("/steam/match");
        assertThat(ClientErrorService.normalizePage("/en/library/share/AbCdEfGhIjKlMnOpQrStUv")).isEqualTo("/library/share/:id");
        assertThat(ClientErrorService.normalizePage("/ko/game/1145360")).isEqualTo("/game/:n");
        assertThat(ClientErrorService.normalizePage("/ko")).isEqualTo("/");
        assertThat(ClientErrorService.normalizePage("https://evil.example/x")).isEqualTo("(unknown)");
        assertThat(ClientErrorService.normalizePage(null)).isEqualTo("(unknown)");
    }

    // URL 쿼리를 지우고 공백을 줄여 200자로 자른다
    @Test
    void normalizeMessage_stripsQueryAndCollapsesSpaces() {
        assertThat(ClientErrorService.normalizeMessage("img-src  https://cdn.example/a.png?token=secret\nblocked"))
                .isEqualTo("img-src https://cdn.example/a.png blocked");
        assertThat(ClientErrorService.normalizeMessage("x".repeat(300))).hasSize(200);
        assertThat(ClientErrorService.normalizeMessage("   ")).isEmpty();
    }

    @Test
    void record_skipsBlankMessage_andSwallowsFailure() {
        OpsRepository repo = mock(OpsRepository.class);
        ClientErrorService service = new ClientErrorService(repo, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

        service.record("JS", "/ko", "   ");
        verify(repo, never()).addClientError(any(), anyString(), anyString(), anyString());

        doThrow(new RuntimeException("db")).when(repo).addClientError(any(), anyString(), anyString(), anyString());
        service.record("JS", "/ko/steam", "TypeError: x is undefined");
        verify(repo).addClientError(Instant.EPOCH, "JS", "/steam", "TypeError: x is undefined");
    }
}
