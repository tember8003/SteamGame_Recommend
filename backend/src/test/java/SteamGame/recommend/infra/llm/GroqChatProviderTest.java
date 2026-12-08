package SteamGame.recommend.infra.llm;

import SteamGame.recommend.config.StringCleanerSerializer;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.codec.json.JacksonJsonEncoder;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Map;
import java.util.Optional;

import SteamGame.recommend.domain.ops.AiUsageRecorder;
import SteamGame.recommend.domain.ops.OpsRepository;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class GroqChatProviderTest {

    MockWebServer server;
    String url;
    ObjectMapper objectMapper;
    GroqChatProvider provider;

    @BeforeEach
    void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        objectMapper = new ObjectMapper();
        url = server.url("").toString().replaceAll("/$", "");
        provider = new GroqChatProvider(objectMapper, WebClient.builder(), "test-key", url, "openai/gpt-oss-20b", 5000);
    }

    @AfterEach
    void tearDown() throws Exception {
        server.shutdown();
    }

    private ChatRequest req() {
        return new ChatRequest("sys", "친구 3명", "c", Map.of("type", "object"), 0, 512);
    }

    @Test
    void parsesContentAndSendsBearerAndSchema() throws Exception {
        server.enqueue(new MockResponse().addHeader("Content-Type", "application/json").setBody(
                "{\"choices\":[{\"message\":{\"content\":\"{\\\"players\\\":3}\"}}]}"));

        Optional<String> out = provider.complete(req());

        assertThat(out).contains("{\"players\":3}");
        RecordedRequest recorded = server.takeRequest();
        assertThat(recorded.getHeader("Authorization")).isEqualTo("Bearer test-key");
        assertThat(recorded.getBody().readUtf8()).contains("json_schema").contains("openai/gpt-oss-20b");
    }

    @Test
    void disabledWhenKeyBlank() {
        GroqChatProvider p = new GroqChatProvider(objectMapper, WebClient.builder(), "", url, "openai/gpt-oss-20b", 5000);
        assertThat(p.isEnabled()).isFalse();
    }

    @Test
    void completeReturnsEmptyImmediatelyWhenKeyBlank() {
        GroqChatProvider p = new GroqChatProvider(objectMapper, WebClient.builder(), "", url, "openai/gpt-oss-20b", 5000);
        assertThat(p.complete(req())).isEmpty();
        assertThat(server.getRequestCount()).isEqualTo(0);
    }

    @Test
    void fallbackReturnsEmpty() {
        assertThat(provider.fallback(req(), new RuntimeException("x"))).isEmpty();
    }

    @Test
    void malformedBodyReturnsEmpty() {
        server.enqueue(new MockResponse().addHeader("Content-Type", "application/json").setBody("not json"));
        assertThat(provider.complete(req())).isEmpty();
    }

    @Test
    void koreanBodyPreservedEvenWhenBuilderEncoderCorrupts() throws Exception {
        // 기본 ObjectMapper 의 StringCleanerSerializer 가 붙은 오염 인코더를 빌더에 심어도
        // provider 가 깨끗한 인코더로 덮어써 아웃바운드 본문에 한글 원문이 보존되는지 검증한다
        SimpleModule cleaner = new SimpleModule();
        cleaner.addSerializer(String.class, new StringCleanerSerializer());
        JsonMapper poisoned = JsonMapper.builder().addModule(cleaner).build();
        WebClient.Builder poisonedBuilder = WebClient.builder()
                .codecs(c -> c.defaultCodecs().jacksonJsonEncoder(
                        new JacksonJsonEncoder(poisoned, MediaType.APPLICATION_JSON)));
        GroqChatProvider p = new GroqChatProvider(objectMapper, poisonedBuilder, "test-key", url, "openai/gpt-oss-20b", 5000);

        server.enqueue(new MockResponse().addHeader("Content-Type", "application/json").setBody(
                "{\"choices\":[{\"message\":{\"content\":\"{}\"}}]}"));
        p.complete(new ChatRequest("sys", "친구 3명이랑 호러 빼줘", "c", Map.of("type", "object"), 0, 512));

        String sentBody = server.takeRequest().getBody().readUtf8();
        assertThat(sentBody).contains("친구 3명이랑 호러 빼줘");
        assertThat(sentBody).doesNotContain("®").doesNotContain("™");
    }

    @Test
    void idAndTimeoutAreExposedForRouter() {
        assertThat(provider.id()).isEqualTo("groq");
        assertThat(provider.timeoutMs()).isEqualTo(5000);
    }

    // 모델이 스키마에 맞는 JSON 을 못 만든 것은 장애가 아니라 형식 실패라 서킷 실패로 세지 않고 다음 제공자로 넘긴다
    @Test
    void jsonValidateFailedIsInvalidNotFailure() {
        OpsRepository repo = mock(OpsRepository.class);
        GroqChatProvider p = new GroqChatProvider(objectMapper, WebClient.builder(), "k", url, "m", 5000,
                new AiUsageRecorder(repo));
        server.enqueue(new MockResponse().setResponseCode(400).addHeader("Content-Type", "application/json").setBody(
                "{\"error\":{\"message\":\"Failed to generate JSON.\",\"type\":\"invalid_request_error\",\"code\":\"json_validate_failed\"}}"));

        assertThat(p.complete(req())).isEmpty();
        verify(repo).addAiUsage(any(), eq("groq"), eq("c"), eq("invalid"), eq(0L));
    }

    @Test
    void otherBadRequestIsStillThrown() {
        server.enqueue(new MockResponse().setResponseCode(400).addHeader("Content-Type", "application/json").setBody(
                "{\"error\":{\"message\":\"bad model\",\"type\":\"invalid_request_error\",\"code\":\"model_not_found\"}}"));

        assertThatThrownBy(() -> provider.complete(req())).isInstanceOf(ResponseStatusException.class);
    }

    // 보낸 요청은 성공이면 토큰 수와 함께, 실패면 결과 종류로 사용량에 남긴다
    @Test
    void recordsUsage_tokensOnSuccess_andRateLimitOnFailure() {
        SteamGame.recommend.domain.ops.OpsRepository repo = org.mockito.Mockito.mock(SteamGame.recommend.domain.ops.OpsRepository.class);
        GroqChatProvider p = new GroqChatProvider(objectMapper, WebClient.builder(), "k", url, "m", 5000,
                new SteamGame.recommend.domain.ops.AiUsageRecorder(repo));
        server.enqueue(new MockResponse().addHeader("Content-Type", "application/json").setBody(
                "{\"choices\":[{\"message\":{\"content\":\"{}\"}}],\"usage\":{\"total_tokens\":321}}"));
        server.enqueue(new MockResponse().setResponseCode(429));

        p.complete(req());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> p.complete(req()));

        org.mockito.Mockito.verify(repo).addAiUsage(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("groq"),
                org.mockito.ArgumentMatchers.eq("c"), org.mockito.ArgumentMatchers.eq("ok"), org.mockito.ArgumentMatchers.eq(321L));
        org.mockito.Mockito.verify(repo).addAiUsage(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("groq"),
                org.mockito.ArgumentMatchers.eq("c"), org.mockito.ArgumentMatchers.eq("rate_limited"), org.mockito.ArgumentMatchers.eq(0L));
    }
}
