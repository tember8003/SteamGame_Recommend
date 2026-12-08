package SteamGame.recommend.infra.llm;

import SteamGame.recommend.domain.ops.AiOutcome;
import SteamGame.recommend.domain.ops.AiUsageRecorder;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// Claude Messages API 를 실제로 부르는 쪽, 부를지 말지는 ClaudeChatProvider 가 정한다
@Slf4j
@Component
public class ClaudeApiClient {

    static final String CIRCUIT = "claudeApi";
    private static final int MAX_TOKENS = 256;
    // 지출 한도, 키 오류, 결제 문제는 다시 불러도 같은 답이라 잠시 끔
    private static final Set<Integer> DISABLING_STATUSES = Set.of(400, 401, 402, 403);

    private final ObjectMapper objectMapper;
    private final WebClient webClient;
    private final String apiKey;
    private final String baseUrl;
    private final String model;
    private final String version;
    private final long timeoutMs;
    private final Duration disableFor;
    private final AiUsageRecorder usage;
    private final Clock clock;
    private volatile Instant disabledUntil = Instant.MIN;

    @Autowired
    public ClaudeApiClient(ObjectMapper objectMapper, WebClient.Builder webClientBuilder,
                           @Value("${app.claude.api-key:}") String apiKey,
                           @Value("${app.claude.base-url:https://api.anthropic.com/v1/messages}") String baseUrl,
                           @Value("${app.claude.model:claude-haiku-5-5}") String model,
                           @Value("${app.claude.version:2026-10-21}") String version,
                           @Value("${app.claude.timeout-ms:6000}") long timeoutMs,
                           @Value("${app.claude.disable-minutes:10}") long disableMinutes,
                           AiUsageRecorder usage) {
        this(objectMapper, webClientBuilder, apiKey, baseUrl, model, version, timeoutMs, disableMinutes, usage,
                Clock.systemUTC());
    }

    ClaudeApiClient(ObjectMapper objectMapper, WebClient.Builder webClientBuilder, String apiKey, String baseUrl,
                    String model, String version, long timeoutMs, long disableMinutes, AiUsageRecorder usage, Clock clock) {
        this.objectMapper = objectMapper;
        this.webClient = LlmWebClientSupport.build(webClientBuilder);
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.model = model;
        this.version = version;
        this.timeoutMs = timeoutMs;
        this.disableFor = Duration.ofMinutes(disableMinutes);
        this.usage = usage;
        this.clock = clock;
    }

    public boolean isEnabled() {
        return apiKey != null && !apiKey.isBlank() && !clock.instant().isBefore(disabledUntil);
    }

    public long timeoutMs() {
        return timeoutMs;
    }

    // 키 없이 배포하면 비상 경로가 없다는 것을 기동 시점에 드러냄
    @PostConstruct
    void warnIfDisabled() {
        if (apiKey == null || apiKey.isBlank()) {
            log.warn("ANTHROPIC_API_KEY 가 비어 Claude 비상 제공자가 비활성임");
        }
    }

    // 400~403 은 다시 불러도 같은 답이라 여기서 끄고 빈 값을 돌려줌, 그 밖의 오류와 타임아웃은 던져서 차단기가 세게 함
    @CircuitBreaker(name = CIRCUIT, fallbackMethod = "fallback")
    public Optional<String> send(ChatRequest request) {
        Map<String, Object> body = Map.of(
                "model", model,
                "max_tokens", MAX_TOKENS,
                // 짧은 추출에 생각 토큰을 쓰면 느려지고 비용만 늘어서 끔
                "thinking", Map.of("type", "disabled"),
                "system", request.system(),
                "messages", List.of(Map.of("role", "user", "content", request.user())),
                "output_config", Map.of("format", Map.of(
                        "type", "json_schema",
                        "schema", toClaudeSchema(request.jsonSchema())))
        );

        String raw;
        try {
            raw = webClient.post()
                    .uri(baseUrl)
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", version)
                    .bodyValue(body)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, resp -> resp.bodyToMono(String.class)
                            .defaultIfEmpty("")
                            .flatMap(errorBody -> Mono.error(DISABLING_STATUSES.contains(resp.statusCode().value())
                                    ? new DisablingException(resp.statusCode().value(), errorType(errorBody))
                                    : new ResponseStatusException(resp.statusCode(), "Claude API 오류"))))
                    .bodyToMono(String.class)
                    .timeout(Duration.ofMillis(timeoutMs))
                    .block();
        } catch (DisablingException e) {
            disabledUntil = clock.instant().plus(disableFor);
            // 응답 본문에는 사용자 문장이 섞일 수 있어 상태 코드와 오류 종류만 남김
            log.warn("Claude 가 {} {} 를 돌려줘 {}분 동안 끔", e.status, e.errorType, disableFor.toMinutes());
            usage.record(AiUsageRecorder.CLAUDE, request.schemaName(), AiOutcome.CLIENT_ERROR, 0);
            return Optional.empty();
        } catch (RuntimeException e) {
            usage.failure(AiUsageRecorder.CLAUDE, request.schemaName(), e);
            throw e;
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(raw);
        } catch (Exception e) {
            // 하루 몫은 이미 썼으므로 사용량에도 남겨 두 숫자를 맞춤, 본문에 사용자 문장이 있을 수 있어 종류만 로그에 남김
            log.warn("Claude 응답을 해석하지 못함: {}", e.getClass().getSimpleName());
            usage.record(AiUsageRecorder.CLAUDE, request.schemaName(), AiOutcome.INVALID, 0);
            return Optional.empty();
        }
        long tokens = root.path("usage").path("input_tokens").asLong(0) + root.path("usage").path("output_tokens").asLong(0);
        String stop = root.path("stop_reason").asString("");
        // 거절이나 출력 상한 도달은 스키마를 지키지 못했을 수 있어 쓰지 않음
        if ("refusal".equals(stop) || "max_tokens".equals(stop)) {
            usage.record(AiUsageRecorder.CLAUDE, request.schemaName(), AiOutcome.INVALID, tokens);
            return Optional.empty();
        }
        usage.success(AiUsageRecorder.CLAUDE, request.schemaName(), tokens);
        for (JsonNode block : root.path("content")) {
            if ("text".equals(block.path("type").asString("")) && !block.path("text").asString("").isBlank()) {
                return Optional.of(block.path("text").asString());
            }
        }
        return Optional.empty();
    }

    public Optional<String> fallback(ChatRequest request, Throwable ex) {
        if (ex instanceof CallNotPermittedException) {
            usage.circuitOpen(AiUsageRecorder.CLAUDE, request.schemaName());
        }
        log.info("Claude API 실패 (schema={}): {}", request.schemaName(), ex.getMessage());
        return Optional.empty();
    }

    // 구조화 출력이 type 배열 표기를 약속하지 않아, 최상위 필드의 ["integer", "null"] 을 anyOf 로 바꿈
    // anyOf 는 나열한 모양 중 하나만 맞으면 된다는 JSON Schema 표기라 [{"type":"integer"},{"type":"null"}] 은 같은 뜻임
    ObjectNode toClaudeSchema(Map<String, Object> schema) {
        ObjectNode root = objectMapper.valueToTree(schema);
        if (!(root.get("properties") instanceof ObjectNode properties)) {
            return root;
        }
        List<String> names = new ArrayList<>(properties.propertyNames());
        for (String name : names) {
            JsonNode type = properties.path(name).path("type");
            if (type.isArray()) {
                ArrayNode anyOf = objectMapper.createArrayNode();
                type.forEach(t -> anyOf.addObject().set("type", t));
                properties.putObject(name).set("anyOf", anyOf);
            }
        }
        return root;
    }

    private String errorType(String errorBody) {
        try {
            return objectMapper.readTree(errorBody).path("error").path("type").asString("unknown");
        } catch (Exception e) {
            return "unknown";
        }
    }

    private static final class DisablingException extends RuntimeException {
        final int status;
        final String errorType;

        DisablingException(int status, String errorType) {
            super("Claude " + status, null, false, false);
            this.status = status;
            this.errorType = errorType;
        }
    }
}
