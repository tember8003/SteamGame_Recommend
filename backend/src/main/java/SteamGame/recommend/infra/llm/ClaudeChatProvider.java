package SteamGame.recommend.infra.llm;

import SteamGame.recommend.domain.ops.AiLimitProperties;
import SteamGame.recommend.domain.ops.AiOutcome;
import SteamGame.recommend.domain.ops.AiQuotaRepository;
import SteamGame.recommend.domain.ops.AiUsageRecorder;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.util.concurrent.Semaphore;

// Groq 와 Gemini 가 쓸 수 있는 결과를 주지 못할 때만 불리는 유료 제공자, 여기서는 부를지 말지만 정함
@Slf4j
@Component
@Order(3)
public class ClaudeChatProvider implements ChatCompletionProvider {

    // 관리자 화면의 오늘 사용량이 태평양 시간 날짜로 세므로 하루 상한도 같은 날짜로 셈
    private static final ZoneId QUOTA_ZONE = ZoneId.of("America/Los_Angeles");

    private final ClaudeApiClient client;
    private final Semaphore inFlight;
    private final AiQuotaRepository quota;
    private final AiLimitProperties limits;
    private final AiUsageRecorder usage;
    private final CircuitBreakerRegistry registry;
    private final Clock clock;

    @Autowired
    public ClaudeChatProvider(ClaudeApiClient client,
                              @Value("${app.claude.max-concurrent:2}") int maxConcurrent,
                              AiQuotaRepository quota, AiLimitProperties limits, AiUsageRecorder usage,
                              ObjectProvider<CircuitBreakerRegistry> registry) {
        this(client, new Semaphore(maxConcurrent), quota, limits, usage, registry.getIfAvailable(), Clock.systemUTC());
    }

    ClaudeChatProvider(ClaudeApiClient client, Semaphore inFlight, AiQuotaRepository quota, AiLimitProperties limits,
                       AiUsageRecorder usage, CircuitBreakerRegistry registry, Clock clock) {
        this.client = client;
        this.inFlight = inFlight;
        this.quota = quota;
        this.limits = limits;
        this.usage = usage;
        this.registry = registry;
        this.clock = clock;
    }

    @Override
    public String id() {
        return AiUsageRecorder.CLAUDE;
    }

    @Override
    public boolean isEnabled() {
        return client.isEnabled();
    }

    @Override
    public long timeoutMs() {
        return client.timeoutMs();
    }

    @Override
    public Optional<String> complete(ChatRequest request) {
        if (!client.isEnabled()) {
            return Optional.empty();
        }
        // 차단기가 열려 실제로 부르지 못할 요청에 하루 몫을 쓰지 않게 확보 전에 봄
        if (circuitOpen()) {
            usage.circuitOpen(AiUsageRecorder.CLAUDE, request.schemaName());
            return Optional.empty();
        }
        if (!inFlight.tryAcquire()) {
            usage.record(AiUsageRecorder.CLAUDE, request.schemaName(), AiOutcome.BUSY, 0);
            return Optional.empty();
        }
        try {
            if (!reserveToday(request)) {
                return Optional.empty();
            }
            return client.send(request);
        } finally {
            inFlight.release();
        }
    }

    // 열린 차단기는 허락을 구하는 호출이 있어야 대기 시간 뒤 반쯤 열림으로 넘어가므로 상태만 보지 않고 허락을 구함
    // 허락을 받으면 바로 돌려주고, 실제 호출이 차단기를 거칠 때 다시 받음
    private boolean circuitOpen() {
        if (registry == null) {
            return false;
        }
        return registry.find(ClaudeApiClient.CIRCUIT)
                .map(cb -> {
                    CircuitBreaker.State state = cb.getState();
                    if (state != CircuitBreaker.State.OPEN && state != CircuitBreaker.State.FORCED_OPEN) {
                        return false;
                    }
                    if (!cb.tryAcquirePermission()) {
                        return true;
                    }
                    cb.releasePermission();
                    return false;
                })
                .orElse(false);
    }

    // 상한을 확인하지 못하면 비용을 막을 수 없어 부르지 않음, DB 문제를 Claude 차단기 실패로 세지 않으려고 여기서 잡음
    private boolean reserveToday(ChatRequest request) {
        LocalDate day = LocalDate.ofInstant(clock.instant(), QUOTA_ZONE);
        try {
            if (quota.tryReserve(AiUsageRecorder.CLAUDE, day, limits.limitOf(AiUsageRecorder.CLAUDE))) {
                return true;
            }
            usage.record(AiUsageRecorder.CLAUDE, request.schemaName(), AiOutcome.QUOTA, 0);
        } catch (DataAccessException e) {
            log.warn("Claude 하루 상한을 확인하지 못해 부르지 않음: {}", e.getClass().getSimpleName());
            usage.record(AiUsageRecorder.CLAUDE, request.schemaName(), AiOutcome.QUOTA_ERROR, 0);
        }
        return false;
    }
}
