package SteamGame.recommend.infra.llm;

import SteamGame.recommend.domain.ops.AiUsageRecorder;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

// Gemini chat completion 제공자임, Groq 실패 시 폴백으로 쓰임, jsonSchema 는 무시하고 프롬프트로 출력 형식을 유도함
@Slf4j
@Component
@Order(2)
public class GeminiChatProvider implements ChatCompletionProvider {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final ObjectMapper objectMapper;
    private final WebClient webClient;
    private final String apiKey;
    private final String chatUrl;
    private final AiUsageRecorder usage;

    // 사용량을 기록하지 않는 생성 경로, 단위 테스트가 쓴다
    public GeminiChatProvider(ObjectMapper objectMapper, WebClient.Builder webClientBuilder, String apiKey, String chatUrl) {
        this(objectMapper, webClientBuilder, apiKey, chatUrl, AiUsageRecorder.NOOP);
    }

    @Autowired
    public GeminiChatProvider(ObjectMapper objectMapper, WebClient.Builder webClientBuilder,
                               @Value("${spring.ai.google.api-key:}") String apiKey,
                               @Value("${app.gemini.chat-url:https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent}") String chatUrl,
                               AiUsageRecorder usage) {
        this.usage = usage;
        this.objectMapper = objectMapper;
        this.webClient = LlmWebClientSupport.build(webClientBuilder);
        this.apiKey = apiKey;
        this.chatUrl = chatUrl;
    }

    @Override
    public String id() {
        return AiUsageRecorder.GEMINI;
    }

    @Override
    public long timeoutMs() {
        return TIMEOUT.toMillis();
    }

    @Override
    public boolean isEnabled() {
        return apiKey != null && !apiKey.isBlank();
    }

    // 네트워크, HTTP 오류(onStatus 의 ResponseStatusException, timeout, 연결오류)는 잡지 않고 그대로 던져 Resilience4j 프록시가 실패로 기록하게 함
    // 파싱 실패만 이 메서드 안에서 흡수함, 서킷브레이커 개폐는 스프링 빈 간 호출(프록시 경유)에서만 걸리므로 단위테스트가 아니라 수기,통합 검증 대상임
    @Override
    @CircuitBreaker(name = "geminiApi", fallbackMethod = "fallback")
    public Optional<String> complete(ChatRequest request) {
        if (!isEnabled()) {
            return Optional.empty();
        }

        String prompt = request.system() + "\n" + request.user();
        Map<String, Object> body = Map.of(
                "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt)))),
                "generationConfig", Map.of(
                        "temperature", request.temperature(),
                        "maxOutputTokens", request.maxTokens()
                )
        );

        // Groq 가 실패하거나 꺼져 있을 때만 여기로 오므로 이 호출 수가 곧 Gemini 대체 횟수다
        String raw;
        try {
            raw = webClient.post()
                    .uri(chatUrl)
                    // URL 에 키가 있으면 예외 로그와 지표 uri 라벨에 남으므로 헤더로 보낸다
                    .header("x-goog-api-key", apiKey)
                    .bodyValue(body)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, resp ->
                            Mono.error(new ResponseStatusException(resp.statusCode(), "Gemini API 오류")))
                    .bodyToMono(String.class)
                    .timeout(TIMEOUT)
                    .block();
        } catch (RuntimeException e) {
            usage.failure(AiUsageRecorder.GEMINI, request.schemaName(), e);
            throw e;
        }
        usage.success(AiUsageRecorder.GEMINI, request.schemaName(), totalTokens(raw));

        try {
            JsonNode candidates = objectMapper.readTree(raw).path("candidates");
            if (!candidates.isArray() || candidates.isEmpty()) {
                return Optional.empty();
            }
            String text = candidates.path(0).path("content").path("parts").path(0).path("text").asString("");
            if (text.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(text);
        } catch (Exception e) {
            log.error("Gemini 응답 파싱 실패", e);
            return Optional.empty();
        }
    }

    // 응답의 usageMetadata.totalTokenCount, 읽지 못하면 0
    private long totalTokens(String raw) {
        try {
            return objectMapper.readTree(raw).path("usageMetadata").path("totalTokenCount").asLong(0);
        } catch (Exception e) {
            return 0;
        }
    }

    public Optional<String> fallback(ChatRequest request, Throwable ex) {
        if (ex instanceof CallNotPermittedException) {
            usage.circuitOpen(AiUsageRecorder.GEMINI, request.schemaName());
        }
        log.info("Gemini API 실패 (schema={}): {}", request.schemaName(), ex.getMessage());
        return Optional.empty();
    }
}
