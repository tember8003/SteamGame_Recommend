package SteamGame.recommend.infra.llm;

import SteamGame.recommend.domain.ops.AiLimitProperties;
import SteamGame.recommend.domain.ops.AiQuotaRepository;
import SteamGame.recommend.domain.ops.AiUsageRecorder;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import SteamGame.recommend.infra.llm.ClaudeApiClientTest.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Semaphore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// 부를지 말지 판단하는 쪽, 실제 호출은 ClaudeApiClient 가 맡는다
class ClaudeChatProviderTest {

    ClaudeApiClient client = mock(ClaudeApiClient.class);
    AiQuotaRepository quota = mock(AiQuotaRepository.class);
    AiUsageRecorder usage = mock(AiUsageRecorder.class);
    AiLimitProperties limits = new AiLimitProperties();
    CircuitBreakerRegistry registry = CircuitBreakerRegistry.ofDefaults();
    Semaphore inFlight = new Semaphore(2);
    Clock clock = Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), ZoneOffset.UTC);
    ClaudeChatProvider provider;

    @BeforeEach
    void setUp() {
        limits.setDailyLimit(Map.of("claude", 100));
        when(client.isEnabled()).thenReturn(true);
        when(client.timeoutMs()).thenReturn(6000L);
        when(quota.tryReserve(anyString(), any(), anyInt())).thenReturn(true);
        when(client.send(any())).thenReturn(Optional.of("{\"tags\":[\"Co-op\"]}"));
        provider = new ClaudeChatProvider(client, inFlight, quota, limits, usage, registry, clock);
    }

    @Test
    void callsClientWhenAllowed() {
        assertThat(provider.complete(ClaudeApiClientTest.req())).contains("{\"tags\":[\"Co-op\"]}");
        assertThat(inFlight.availablePermits()).isEqualTo(2);
    }

    @Test
    void idEnabledAndTimeoutComeFromClient() {
        when(client.isEnabled()).thenReturn(false);

        assertThat(provider.id()).isEqualTo("claude");
        assertThat(provider.isEnabled()).isFalse();
        assertThat(provider.timeoutMs()).isEqualTo(6000);
    }

    @Test
    void disabledClientIsNotCalled() {
        when(client.isEnabled()).thenReturn(false);

        assertThat(provider.complete(ClaudeApiClientTest.req())).isEmpty();
        verify(quota, never()).tryReserve(anyString(), any(), anyInt());
        verify(client, never()).send(any());
    }

    // 차단기가 열려 실제로 부르지 못할 요청에 하루 몫을 쓰지 않게 확보 전에 본다
    @Test
    void openCircuitSkipsQuotaAndClient() {
        registry.circuitBreaker("claudeApi").transitionToOpenState();

        assertThat(provider.complete(ClaudeApiClientTest.req())).isEmpty();
        verify(quota, never()).tryReserve(anyString(), any(), anyInt());
        verify(client, never()).send(any());
        verify(usage).circuitOpen("claude", "constraints");
    }

    // Resilience4j 는 허락을 구하는 호출이 있어야 열림에서 반쯤 열림으로 넘어감, 상태만 보고 건너뛰면 영영 열려 있음
    @Test
    void openCircuitRecoversAfterWaitDuration() {
        MutableClock cbClock = new MutableClock(Instant.parse("2026-12-08T10:00:00Z"));
        CircuitBreakerRegistry timed = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .waitDurationInOpenState(Duration.ofSeconds(10))
                .clock(cbClock)
                .build());
        timed.circuitBreaker("claudeApi").transitionToOpenState();
        provider = new ClaudeChatProvider(client, inFlight, quota, limits, usage, timed, clock);

        assertThat(provider.complete(ClaudeApiClientTest.req())).isEmpty();
        verify(client, never()).send(any());

        cbClock.now = cbClock.now.plusSeconds(11);

        assertThat(provider.complete(ClaudeApiClientTest.req())).contains("{\"tags\":[\"Co-op\"]}");
        assertThat(timed.circuitBreaker("claudeApi").getState()).isEqualTo(CircuitBreaker.State.HALF_OPEN);
    }

    @Test
    void concurrencyLimitSendsNothing() throws Exception {
        inFlight.acquire(2);

        assertThat(provider.complete(ClaudeApiClientTest.req())).isEmpty();
        verify(usage).record("claude", "constraints", "busy", 0);
        verify(quota, never()).tryReserve(anyString(), any(), anyInt());
        verify(client, never()).send(any());
    }

    @Test
    void quotaExhaustedSendsNothing() {
        when(quota.tryReserve(anyString(), any(), anyInt())).thenReturn(false);

        assertThat(provider.complete(ClaudeApiClientTest.req())).isEmpty();
        verify(usage).record("claude", "constraints", "quota", 0);
        verify(client, never()).send(any());
        assertThat(inFlight.availablePermits()).isEqualTo(2);
    }

    @Test
    void quotaUsesConfiguredLimitAndPacificDate() {
        // 07:30 UTC 는 태평양 시간으로 전날 23:30 이다, 관리자 화면의 오늘 사용량과 같은 날짜로 센다
        provider = new ClaudeChatProvider(client, inFlight, quota, limits, usage, registry,
                Clock.fixed(Instant.parse("2026-12-08T07:30:00Z"), ZoneOffset.UTC));

        provider.complete(ClaudeApiClientTest.req());

        verify(quota).tryReserve("claude", LocalDate.of(2026, 12, 7), 100);
    }

    // DB 가 흔들린 것을 Claude 장애로 세면 관리자 화면에 원인이 잘못 보이므로 따로 남기고 빈 값을 돌려준다
    @Test
    void quotaStoreFailureSendsNothingAndReleasesPermit() {
        when(quota.tryReserve(anyString(), any(), anyInt())).thenThrow(new DataAccessResourceFailureException("db down"));

        assertThat(provider.complete(ClaudeApiClientTest.req())).isEmpty();
        verify(usage).record("claude", "constraints", "quota_error", 0);
        verify(client, never()).send(any());
        assertThat(inFlight.availablePermits()).isEqualTo(2);
    }

    // 실제 호출의 실패는 차단기와 라우터가 보도록 그대로 올리고, 자리는 돌려준다
    @Test
    void clientFailureIsPropagatedAndPermitReleased() {
        when(client.send(any())).thenThrow(new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS));

        assertThatThrownBy(() -> provider.complete(ClaudeApiClientTest.req())).isInstanceOf(ResponseStatusException.class);
        assertThat(inFlight.availablePermits()).isEqualTo(2);
    }
}
