package SteamGame.recommend.domain.ops;

import SteamGame.recommend.domain.metrics.dto.MetricsStatusDTO;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class OpsStatusServiceTest {

    // 2026-12-02 12:30 UTC, 최근 칸은 11:00 부터, 태평양 날짜 시작은 08:00 UTC
    static final Instant NOW = Instant.parse("2026-12-02T12:30:00Z");
    static final Instant RECENT = Instant.parse("2026-12-02T11:00:00Z");
    static final Instant PACIFIC_DAY = Instant.parse("2026-12-02T08:00:00Z");

    final OpsRepository repo = mock(OpsRepository.class);
    final AiLimitProperties limits = new AiLimitProperties();

    @SuppressWarnings("unchecked")
    OpsStatusService service() {
        ObjectProvider<CircuitBreakerRegistry> registry = mock(ObjectProvider.class);
        when(registry.getIfAvailable()).thenReturn(CircuitBreakerRegistry.ofDefaults());
        return new OpsStatusService(repo, new RejectIpTracker(Clock.fixed(NOW, ZoneOffset.UTC)), limits, registry,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void warnings_quotaAndSpikes() {
        limits.setDailyLimit(Map.of("gemini-embed", 1000, "groq", 0));
        when(repo.aiCallsByProvider(PACIFIC_DAY)).thenReturn(Map.of("gemini-embed", 850L, "groq", 999_999L));
        when(repo.aiCalls(eq(RECENT), any())).thenReturn(40L);
        when(repo.aiCalls(eq(RECENT.minusSeconds(168 * 3600)), eq(RECENT))).thenReturn(0L);
        when(repo.blockedRequests(eq(RECENT), any())).thenReturn(10L);
        when(repo.clientErrors(eq(RECENT), any())).thenReturn(25L);
        when(repo.clientErrors(eq(RECENT.minusSeconds(168 * 3600)), eq(RECENT))).thenReturn(168L);

        assertThat(service().warnings()).containsExactly(
                new MetricsStatusDTO.Warning(OpsHealth.AI_QUOTA_NEAR, "gemini-embed"),
                new MetricsStatusDTO.Warning(OpsHealth.AI_SPIKE, "ai"),
                new MetricsStatusDTO.Warning(OpsHealth.FRONTEND_ERRORS, "frontend"));
    }

    @Test
    void ops_fillsProvidersWithLimitsAndClosedCircuits() {
        limits.setDailyLimit(Map.of("groq", 1000));
        when(repo.aiCallsByProvider(PACIFIC_DAY)).thenReturn(Map.of("groq", 250L));

        MetricsStatusDTO.Ops ops = service().ops();

        assertThat(ops.ai().providers()).containsExactly(
                new MetricsStatusDTO.AiProvider("groq", 250, 1000, 25),
                new MetricsStatusDTO.AiProvider("gemini", 0, null, null),
                new MetricsStatusDTO.AiProvider("gemini-embed", 0, null, null),
                new MetricsStatusDTO.AiProvider("claude", 0, null, null));
        assertThat(ops.ai().circuits()).extracting(MetricsStatusDTO.Circuit::state).containsOnly("CLOSED");
        assertThat(ops.ai().circuits()).extracting(MetricsStatusDTO.Circuit::name).contains("claudeApi");
        assertThat(ops.rejects().topIps()).isEmpty();
    }
}
