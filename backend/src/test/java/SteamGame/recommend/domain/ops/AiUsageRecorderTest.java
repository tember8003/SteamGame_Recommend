package SteamGame.recommend.domain.ops;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AiUsageRecorderTest {

    @Test
    void outcomeOf_classifiesStatusTimeoutAndCircuit() {
        assertThat(AiUsageRecorder.outcomeOf(new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS))).isEqualTo("rate_limited");
        assertThat(AiUsageRecorder.outcomeOf(new ResponseStatusException(HttpStatus.BAD_GATEWAY))).isEqualTo("server_error");
        assertThat(AiUsageRecorder.outcomeOf(new ResponseStatusException(HttpStatus.BAD_REQUEST))).isEqualTo("client_error");
        // block() 은 타임아웃을 IllegalStateException 으로 감싸 던지므로 원인까지 따라가 본다
        assertThat(AiUsageRecorder.outcomeOf(new IllegalStateException(new TimeoutException("t")))).isEqualTo("timeout");
        assertThat(AiUsageRecorder.outcomeOf(CallNotPermittedException.createCallNotPermittedException(
                CircuitBreaker.ofDefaults("x")))).isEqualTo("circuit_open");
        assertThat(AiUsageRecorder.outcomeOf(new RuntimeException("boom"))).isEqualTo("error");
    }

    // 기록이 실패해도 호출하는 쪽으로 예외가 새지 않는다
    @Test
    void record_swallowsRepositoryFailure() {
        OpsRepository repo = mock(OpsRepository.class);
        doThrow(new RuntimeException("db down")).when(repo).addAiUsage(any(), anyString(), anyString(), anyString(), anyLong());
        AiUsageRecorder recorder = new AiUsageRecorder(repo, Clock.fixed(Instant.parse("2026-12-02T00:00:00Z"), ZoneOffset.UTC));

        recorder.success("groq", "tags", 120);

        verify(repo).addAiUsage(Instant.parse("2026-12-02T00:00:00Z"), "groq", "tags", "ok", 120);
    }

    @Test
    void noop_writesNothing() {
        AiUsageRecorder.NOOP.success("groq", "tags", 1);
        AiUsageRecorder.NOOP.failure("groq", "tags", new RuntimeException());
    }
}
