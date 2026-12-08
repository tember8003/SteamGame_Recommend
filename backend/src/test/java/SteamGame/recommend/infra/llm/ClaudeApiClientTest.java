package SteamGame.recommend.infra.llm;

import SteamGame.recommend.domain.ops.AiUsageRecorder;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class ClaudeApiClientTest {

    static final String OK_BODY = """
            {"content":[{"type":"text","text":"{\\"tags\\":[\\"Co-op\\"]}"}],"stop_reason":"end_turn",
             "usage":{"input_tokens":1800,"output_tokens":50}}""";

    MockWebServer server;
    ObjectMapper objectMapper = new ObjectMapper();
    AiUsageRecorder usage = mock(AiUsageRecorder.class);
    MutableClock clock = new MutableClock(Instant.parse("2026-12-08T10:00:00Z"));
    ClaudeApiClient client;

    static final class MutableClock extends Clock {
        Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @BeforeEach
    void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        client = client("test-key");
    }

    @AfterEach
    void tearDown() throws Exception {
        server.shutdown();
    }

    private ClaudeApiClient client(String key) {
        return new ClaudeApiClient(objectMapper, WebClient.builder(), key, server.url("/v1/messages").toString(),
                "claude-haiku-5-5", "2026-10-21", 6000, 10, usage, clock);
    }

    static ChatRequest req() {
        Map<String, Object> schema = Map.of(
                "type", "object",
                "properties", Map.of("players", Map.of("type", List.of("integer", "null"))),
                "required", List.of("players"),
                "additionalProperties", false);
        return new ChatRequest("sys", "친구 3명", "constraints", schema, 0, 1024);
    }

    private void enqueue(int status, String body) {
        server.enqueue(new MockResponse().setResponseCode(status).addHeader("Content-Type", "application/json").setBody(body));
    }

    // 차단기는 실제 호출만 세야 하므로 애너테이션은 HTTP 를 보내는 이 클래스에만 둔다
    @Test
    void circuitBreakerWrapsOnlyTheHttpCall() throws Exception {
        CircuitBreaker onSend = ClaudeApiClient.class.getMethod("send", ChatRequest.class).getAnnotation(CircuitBreaker.class);
        assertThat(onSend).isNotNull();
        assertThat(onSend.name()).isEqualTo("claudeApi");
        assertThat(ClaudeChatProvider.class.getMethod("complete", ChatRequest.class).getAnnotation(CircuitBreaker.class)).isNull();
    }

    @Test
    void sendsHeadersAndStructuredOutput() throws Exception {
        enqueue(200, OK_BODY);

        assertThat(client.send(req())).contains("{\"tags\":[\"Co-op\"]}");

        RecordedRequest recorded = server.takeRequest();
        assertThat(recorded.getHeader("x-api-key")).isEqualTo("test-key");
        assertThat(recorded.getHeader("anthropic-version")).isEqualTo("2026-10-21");
        JsonNode body = objectMapper.readTree(recorded.getBody().readUtf8());
        assertThat(body.path("model").asString()).isEqualTo("claude-haiku-5-5");
        assertThat(body.path("max_tokens").asInt()).isEqualTo(256);
        assertThat(body.path("thinking").path("type").asString()).isEqualTo("disabled");
        assertThat(body.path("system").asString()).isEqualTo("sys");
        assertThat(body.path("messages").path(0).path("content").asString()).isEqualTo("친구 3명");
        assertThat(body.path("output_config").path("format").path("type").asString()).isEqualTo("json_schema");
        assertThat(body.path("output_config").path("format").path("schema").path("properties").path("players").has("anyOf")).isTrue();
    }

    // 조건 스키마처럼 최상위 필드에 nullable 표기가 있으면 anyOf 로 바꾸고 나머지는 그대로 둔다
    @Test
    void convertsTopLevelNullableFieldsToAnyOf() {
        Map<String, Object> schema = Map.of(
                "type", "object",
                "properties", Map.of(
                        "players", Map.of("type", List.of("integer", "null")),
                        "excludeTags", Map.of("type", "array", "items", Map.of("type", "string"))),
                "required", List.of("players", "excludeTags"),
                "additionalProperties", false);

        JsonNode converted = client.toClaudeSchema(schema);

        assertThat(converted).isEqualTo(objectMapper.readTree("""
                {"type":"object",
                 "properties":{
                   "players":{"anyOf":[{"type":"integer"},{"type":"null"}]},
                   "excludeTags":{"type":"array","items":{"type":"string"}}},
                 "required":["players","excludeTags"],
                 "additionalProperties":false}"""));
    }

    // 태그 스키마처럼 nullable 표기가 없으면 그대로 보낸다
    @Test
    void schemaWithoutNullableFieldsIsUnchanged() {
        Map<String, Object> schema = Map.of(
                "type", "object",
                "properties", Map.of("tags", Map.of("type", "array", "items", Map.of("type", "string"))),
                "required", List.of("tags"),
                "additionalProperties", false);

        assertThat(client.toClaudeSchema(schema)).isEqualTo(objectMapper.valueToTree(schema));
    }

    @Test
    void refusalOrMaxTokensIsInvalid() {
        enqueue(200, OK_BODY.replace("end_turn", "refusal"));
        enqueue(200, OK_BODY.replace("end_turn", "max_tokens"));

        assertThat(client.send(req())).isEmpty();
        assertThat(client.send(req())).isEmpty();
        verify(usage, times(2)).record(eq("claude"), eq("constraints"), eq("invalid"), anyLong());
    }

    // 하루 몫은 이미 썼으므로 사용량에도 남겨 두 숫자를 맞춘다
    @Test
    void unreadableOkBodyIsRecordedAsInvalid() {
        enqueue(200, "not json");

        assertThat(client.send(req())).isEmpty();
        verify(usage).record("claude", "constraints", "invalid", 0);
    }

    @Test
    void spendLimit400DisablesForAWhile() {
        enqueue(400, "{\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\",\"message\":\"You have reached your specified API usage limits\"}}");

        assertThat(client.send(req())).isEmpty();
        assertThat(client.isEnabled()).isFalse();
        verify(usage).record("claude", "constraints", "client_error", 0);

        clock.now = clock.now.plus(Duration.ofMinutes(11));
        assertThat(client.isEnabled()).isTrue();
    }

    @Test
    void authAndBillingErrorsAlsoDisable() {
        for (int status : new int[]{401, 402, 403}) {
            ClaudeApiClient c = client("k");
            enqueue(status, "{\"type\":\"error\",\"error\":{\"type\":\"x\",\"message\":\"y\"}}");

            assertThat(c.send(req())).isEmpty();
            assertThat(c.isEnabled()).as("status %d", status).isFalse();
        }
    }

    @Test
    void rateLimitAndOverloadAreThrownForCircuitBreaker() {
        enqueue(429, "{\"type\":\"error\",\"error\":{\"type\":\"rate_limit_error\",\"message\":\"slow\"}}");
        enqueue(529, "{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"busy\"}}");

        assertThatThrownBy(() -> client.send(req()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode().value()).isEqualTo(429));
        assertThatThrownBy(() -> client.send(req()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode().value()).isEqualTo(529));
        verify(usage, times(2)).failure(eq("claude"), eq("constraints"), any(ResponseStatusException.class));
        assertThat(client.isEnabled()).isTrue();
    }

    @Test
    void disabledWhenKeyBlank() {
        assertThat(client("").isEnabled()).isFalse();
    }

    @Test
    void usageRecordsInputPlusOutputTokens() {
        enqueue(200, OK_BODY);

        client.send(req());

        verify(usage).success("claude", "constraints", 1850L);
    }

    @Test
    void timeoutIsExposed() {
        assertThat(client.timeoutMs()).isEqualTo(6000);
    }
}
