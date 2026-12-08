package SteamGame.recommend.domain.ops;

import SteamGame.recommend.domain.metrics.dto.MetricsStatusDTO;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

// 운영 상태 응답의 ops 영역(신호등, AI 사용량, 거부 요청, 프론트 오류)과 운영 경고를 만든다
// "오늘"은 한국 날짜, AI 한도의 "오늘"은 무료 한도가 초기화되는 태평양 날짜를 쓴다
@Service
public class OpsStatusService {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");
    static final List<String> PROVIDERS = List.of(AiUsageRecorder.GROQ, AiUsageRecorder.GEMINI, AiUsageRecorder.GEMINI_EMBED,
            AiUsageRecorder.CLAUDE);
    static final List<String> CIRCUITS = List.of("groqApi", "geminiApi", "claudeApi");
    private static final int REJECT_ROWS = 20;
    private static final int TOP_IPS = 5;
    private static final int CLIENT_ERROR_ROWS = 20;

    private final OpsRepository repository;
    private final RejectIpTracker ipTracker;
    private final AiLimitProperties limits;
    private final ObjectProvider<CircuitBreakerRegistry> circuitBreakers;
    private final Clock clock;

    @Autowired
    public OpsStatusService(OpsRepository repository, RejectIpTracker ipTracker, AiLimitProperties limits,
                            ObjectProvider<CircuitBreakerRegistry> circuitBreakers) {
        this(repository, ipTracker, limits, circuitBreakers, Clock.systemUTC());
    }

    OpsStatusService(OpsRepository repository, RejectIpTracker ipTracker, AiLimitProperties limits,
                     ObjectProvider<CircuitBreakerRegistry> circuitBreakers, Clock clock) {
        this.repository = repository;
        this.ipTracker = ipTracker;
        this.limits = limits;
        this.circuitBreakers = circuitBreakers;
        this.clock = clock;
    }

    // 시간 칸은 칸 시작 시각으로 저장되므로 "최근 칸"은 지금 칸과 바로 앞 칸이다
    private static Instant recentFrom(Instant now) {
        return now.truncatedTo(ChronoUnit.HOURS).minus(Duration.ofHours(1));
    }

    private static Instant startOfDay(Instant now, ZoneId zone) {
        return LocalDate.ofInstant(now, zone).atStartOfDay(zone).toInstant();
    }

    public MetricsStatusDTO.Ops ops() {
        Instant now = clock.instant();
        Instant today = startOfDay(now, KST);
        Instant yesterday = today.minus(Duration.ofDays(1));
        Instant week = now.minus(Duration.ofDays(7));
        Instant end = now.plus(Duration.ofHours(1));

        MetricsStatusDTO.Overview overview = new MetricsStatusDTO.Overview(
                repository.visitors(today, end), repository.visitors(yesterday, today),
                repository.completers(today, end), repository.completers(yesterday, today),
                repository.aiCalls(today, end), repository.aiCalls(yesterday, today),
                repository.blockedRequests(today, end), repository.blockedRequests(yesterday, today),
                repository.clientErrors(today, end), repository.clientErrors(yesterday, today),
                repository.visitorsBySource(yesterday, today).stream()
                        .map(s -> new MetricsStatusDTO.SourceCount(s.source(), s.visitors())).toList());

        Map<String, Long> quotaCalls = repository.aiCallsByProvider(startOfDay(now, PACIFIC));
        List<MetricsStatusDTO.AiProvider> providers = PROVIDERS.stream().map(p -> {
            long calls = quotaCalls.getOrDefault(p, 0L);
            int limit = limits.limitOf(p);
            return new MetricsStatusDTO.AiProvider(p, calls, limit > 0 ? limit : null, OpsHealth.usedPercent(calls, limit));
        }).toList();
        MetricsStatusDTO.Ai ai = new MetricsStatusDTO.Ai(providers, toAiRows(repository.aiRows(today)),
                toAiRows(repository.aiRows(week)), circuits());

        MetricsStatusDTO.Rejects rejects = new MetricsStatusDTO.Rejects(
                repository.rejectRows(today, week, REJECT_ROWS).stream()
                        .map(r -> new MetricsStatusDTO.RejectRow(r.route(), r.status(), r.today(), r.week())).toList(),
                ipTracker.top(TOP_IPS).stream().map(c -> new MetricsStatusDTO.IpCount(c.ipHash(), c.count())).toList());

        MetricsStatusDTO.ClientErrors clientErrors = new MetricsStatusDTO.ClientErrors(
                repository.clientErrors(recentFrom(now), end),
                repository.clientErrorRows(week, CLIENT_ERROR_ROWS).stream()
                        .map(r -> new MetricsStatusDTO.ClientErrorRow(r.kind(), r.page(), r.message(), r.count(),
                                r.lastHour().toString())).toList());

        return new MetricsStatusDTO.Ops(overview, ai, rejects, clientErrors);
    }

    // 운영 경고, 수집 경고 뒤에 붙어 디스코드 체크가 같은 방식으로 알린다
    public List<MetricsStatusDTO.Warning> warnings() {
        Instant now = clock.instant();
        Instant recent = recentFrom(now);
        Instant end = now.plus(Duration.ofHours(1));
        Instant baselineFrom = recent.minus(Duration.ofHours(OpsHealth.BASELINE_HOURS));
        List<MetricsStatusDTO.Warning> out = new ArrayList<>();

        Map<String, Long> quotaCalls = repository.aiCallsByProvider(startOfDay(now, PACIFIC));
        for (String p : PROVIDERS) {
            if (OpsHealth.quotaNear(quotaCalls.getOrDefault(p, 0L), limits.limitOf(p))) {
                out.add(new MetricsStatusDTO.Warning(OpsHealth.AI_QUOTA_NEAR, p));
            }
        }
        if (OpsHealth.spike(repository.aiCalls(recent, end), repository.aiCalls(baselineFrom, recent), OpsHealth.AI_SPIKE_MIN)) {
            out.add(new MetricsStatusDTO.Warning(OpsHealth.AI_SPIKE, "ai"));
        }
        if (OpsHealth.spike(repository.blockedRequests(recent, end), repository.blockedRequests(baselineFrom, recent),
                OpsHealth.ABUSE_SPIKE_MIN)) {
            out.add(new MetricsStatusDTO.Warning(OpsHealth.ABUSE_SPIKE, "requests"));
        }
        if (OpsHealth.spike(repository.clientErrors(recent, end), repository.clientErrors(baselineFrom, recent),
                OpsHealth.FRONTEND_ERRORS_MIN)) {
            out.add(new MetricsStatusDTO.Warning(OpsHealth.FRONTEND_ERRORS, "frontend"));
        }
        return out;
    }

    private static List<MetricsStatusDTO.AiRow> toAiRows(List<OpsRepository.AiRow> rows) {
        return rows.stream()
                .map(r -> new MetricsStatusDTO.AiRow(r.provider(), r.purpose(), r.outcome(), r.calls(), r.units()))
                .toList();
    }

    // 서킷 브레이커 상태, 아직 한 번도 쓰이지 않은 이름은 레지스트리에 없어 CLOSED 로 본다
    private List<MetricsStatusDTO.Circuit> circuits() {
        CircuitBreakerRegistry registry = circuitBreakers.getIfAvailable();
        return CIRCUITS.stream().map(name -> {
            String state = registry == null ? "UNKNOWN"
                    : registry.find(name).map(CircuitBreaker::getState).map(Enum::name).orElse("CLOSED");
            return new MetricsStatusDTO.Circuit(name, state);
        }).toList();
    }
}
