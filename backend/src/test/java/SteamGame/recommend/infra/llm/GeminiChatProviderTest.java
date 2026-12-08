package SteamGame.recommend.infra.llm;

import SteamGame.recommend.config.StringCleanerSerializer;
import SteamGame.recommend.domain.ops.AiUsageRecorder;
import SteamGame.recommend.domain.ops.OpsRepository;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.MediaType;
import org.springframework.http.codec.json.JacksonJsonEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class GeminiChatProviderTest {

    MockWebServer server;
    String url;
    ObjectMapper objectMapper;
    GeminiChatProvider provider;

    @BeforeEach
    void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        objectMapper = new ObjectMapper();
        url = server.url("").toString().replaceAll("/$", "");
        provider = new GeminiChatProvider(objectMapper, WebClient.builder(), "test-key", url);
    }

    @AfterEach
    void tearDown() throws Exception {
        server.shutdown();
    }

    private ChatRequest req() {
        return new ChatRequest("sys", "user", "t", Map.of(), 0, 512);
    }

    @Test
    void parsesGeminiTextAndSendsKey() throws Exception {
        server.enqueue(new MockResponse().addHeader("Content-Type", "application/json").setBody(
                "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"[\\\"RPG\\\"]\"}]}}]}"));

        Optional<String> out = provider.complete(new ChatRequest("sys", "user", "t", Map.of(), 0, 512));

        assertThat(out).contains("[\"RPG\"]");
        RecordedRequest req = server.takeRequest();
        assertThat(req.getPath()).doesNotContain("key=");
        assertThat(req.getHeader("x-goog-api-key")).isEqualTo("test-key");
    }

    @Test
    void defaultChatUrlUsesSupportedModel() {
        // gemini-2.0-flash 는 Google 에서 꺼져 404 를 돌려주므로, 설정이 없을 때 쓰는 기본 모델을 고정한다
        new ApplicationContextRunner()
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withBean(WebClient.Builder.class, WebClient::builder)
                .withBean(AiUsageRecorder.class, () -> AiUsageRecorder.NOOP)
                .withBean(GeminiChatProvider.class)
                .run(context -> assertThat((String) ReflectionTestUtils.getField(
                        context.getBean(GeminiChatProvider.class), "chatUrl"))
                        .isEqualTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent"));
    }

    @Test
    void parsesCurrentGenerationResponseWithThoughtSignature() {
        // 운영 키로 gemini-3.5-flash-lite 에 보낸 실제 응답 모양, parts 에 thoughtSignature 가 함께 온다
        server.enqueue(new MockResponse().addHeader("Content-Type", "application/json").setBody("""
                {"candidates":[{"content":{"parts":[{"text":"[\\"RPG\\"]","thoughtSignature":"EqQBCqEBAVjVB3vZ"}],"role":"model"},
                "finishReason":"STOP","index":0}],
                "usageMetadata":{"promptTokenCount":2,"candidatesTokenCount":1,"totalTokenCount":3,
                "promptTokensDetails":[{"modality":"TEXT","tokenCount":2}],"serviceTier":"standard"},
                "modelVersion":"gemini-3.5-flash-lite","responseId":"u2UUa7G_B7HJ0-kP_8PysA8"}
                """));
        AtomicLong recorded = new AtomicLong(-1);
        AiUsageRecorder usage = new AiUsageRecorder((OpsRepository) null) {
            @Override
            public void success(String provider, String purpose, long units) {
                recorded.set(units);
            }
        };
        GeminiChatProvider p = new GeminiChatProvider(objectMapper, WebClient.builder(), "test-key", url, usage);

        assertThat(p.complete(req())).contains("[\"RPG\"]");
        assertThat(recorded.get()).isEqualTo(3);
    }

    @Test
    void idAndTimeoutAreExposedForRouter() {
        assertThat(provider.id()).isEqualTo("gemini");
        assertThat(provider.timeoutMs()).isEqualTo(5000);
    }

    @Test
    void disabledWhenKeyBlank() {
        GeminiChatProvider p = new GeminiChatProvider(objectMapper, WebClient.builder(), "", url);
        assertThat(p.isEnabled()).isFalse();
    }

    @Test
    void completeReturnsEmptyImmediatelyWhenKeyBlank() {
        GeminiChatProvider p = new GeminiChatProvider(objectMapper, WebClient.builder(), "", url);
        assertThat(p.complete(req())).isEmpty();
        assertThat(server.getRequestCount()).isEqualTo(0);
    }

    @Test
    void fallbackReturnsEmpty() {
        // 프록시가 잡은 오류를 흡수하는 폴백 메서드는 항상 empty 를 줌
        assertThat(provider.fallback(req(), new RuntimeException("boom"))).isEmpty();
    }

    @Test
    void malformedBodyReturnsEmpty() {
        // 파싱 실패(구조 안 맞는 응답)는 complete 안에서 흡수해 empty 를 반환함
        server.enqueue(new MockResponse().addHeader("Content-Type", "application/json").setBody("{\"candidates\":[]}"));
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
        GeminiChatProvider p = new GeminiChatProvider(objectMapper, poisonedBuilder, "test-key", url);

        server.enqueue(new MockResponse().addHeader("Content-Type", "application/json").setBody(
                "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"[]\"}]}}]}"));
        p.complete(new ChatRequest("sys", "친구 3명이랑 호러 빼줘", "t", Map.of(), 0, 512));

        String sentBody = server.takeRequest().getBody().readUtf8();
        assertThat(sentBody).contains("친구 3명이랑 호러 빼줘");
        assertThat(sentBody).doesNotContain("®").doesNotContain("™");
    }
}
