package SteamGame.recommend.domain.ops;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.util.concurrent.TimeoutException;

// 외부 AI 호출 한 번을 api_usage 에 더한다, 기록이 실패해도 호출 결과에는 영향을 주지 않는다
// 공급자는 HTTP 요청을 보낸 자리에서 부른다, 재시도로 여러 번 나간 요청도 무료 한도를 깎으므로 따로 센다
@Slf4j
@Component
public class AiUsageRecorder {

    public static final String GROQ = "groq";
    public static final String GEMINI = "gemini";
    public static final String GEMINI_EMBED = "gemini-embed";
    public static final String CLAUDE = "claude";

    // 테스트나 기록이 필요 없는 생성 경로에서 쓰는 빈 기록기
    public static final AiUsageRecorder NOOP = new AiUsageRecorder(null, Clock.systemUTC());

    private final OpsRepository repository;
    private final Clock clock;

    @Autowired
    public AiUsageRecorder(OpsRepository repository) {
        this(repository, Clock.systemUTC());
    }

    AiUsageRecorder(OpsRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public void success(String provider, String purpose, long units) {
        record(provider, purpose, AiOutcome.OK, units);
    }

    public void failure(String provider, String purpose, Throwable error) {
        record(provider, purpose, outcomeOf(error), 0);
    }

    // 서킷이 열려 요청을 보내지 않은 경우, 한도는 깎지 않지만 대체 경로로 넘어간 횟수를 보려고 남긴다
    public void circuitOpen(String provider, String purpose) {
        record(provider, purpose, AiOutcome.CIRCUIT_OPEN, 0);
    }

    public void record(String provider, String purpose, String outcome, long units) {
        if (repository == null) {
            return;
        }
        try {
            repository.addAiUsage(clock.instant(), provider, purpose, outcome, Math.max(0, units));
        } catch (RuntimeException e) {
            log.debug("AI 사용량을 기록하지 못함 provider={} purpose={}", provider, purpose, e);
        }
    }

    // 예외를 화면에서 묶어 볼 결과 이름으로 바꾼다, 429 는 한도 초과라 따로 본다
    public static String outcomeOf(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof CallNotPermittedException) {
                return AiOutcome.CIRCUIT_OPEN;
            }
            if (t instanceof TimeoutException) {
                return AiOutcome.TIMEOUT;
            }
            Integer status = statusOf(t);
            if (status != null) {
                if (status == 429) return AiOutcome.RATE_LIMITED;
                if (status >= 500) return AiOutcome.SERVER_ERROR;
                return AiOutcome.CLIENT_ERROR;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return AiOutcome.ERROR;
    }

    private static Integer statusOf(Throwable t) {
        if (t instanceof ResponseStatusException e) {
            return e.getStatusCode().value();
        }
        if (t instanceof WebClientResponseException e) {
            return e.getStatusCode().value();
        }
        return null;
    }
}
