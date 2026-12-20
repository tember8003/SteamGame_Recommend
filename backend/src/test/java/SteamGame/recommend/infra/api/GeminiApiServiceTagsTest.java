package SteamGame.recommend.infra.api;

import SteamGame.recommend.domain.ops.AiUsageRecorder;
import SteamGame.recommend.infra.llm.ChatCompletionProvider;
import SteamGame.recommend.infra.llm.ChatCompletionRouter;
import SteamGame.recommend.infra.llm.ChatRequest;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GeminiApiServiceTagsTest {

    // 진짜 라우터에 가짜 제공자를 붙여 응답 해석 코드까지 실제로 돌게 한다
    ChatCompletionProvider provider;
    GeminiApiService service;

    @BeforeEach
    void setUp() {
        provider = enabledProvider("groq");
        service = new GeminiApiService(new ObjectMapper(), routerOf(provider));
    }

    static ChatCompletionProvider enabledProvider(String id) {
        ChatCompletionProvider p = mock(ChatCompletionProvider.class);
        when(p.id()).thenReturn(id);
        when(p.isEnabled()).thenReturn(true);
        return p;
    }

    static ChatCompletionRouter routerOf(ChatCompletionProvider... providers) {
        return new ChatCompletionRouter(List.of(providers), AiUsageRecorder.NOOP, 10_000);
    }

    // 스키마대로 빈 목록을 답한 것은 고를 태그가 없다는 정상 답이라 유료 제공자까지 부르지 않는다
    @Test
    void emptyTagArrayIsValidAndStopsChain() {
        ChatCompletionProvider second = enabledProvider("gemini");
        when(provider.complete(any())).thenReturn(Optional.of("{\"tags\":[]}"));
        GeminiApiService chained = new GeminiApiService(new ObjectMapper(), routerOf(provider, second));

        assertThat(chained.getGeminiTags("cozy games")).isEmpty();
        verify(second, never()).complete(any());
    }

    // 원소는 있는데 문자열이 하나도 없거나 tags 키가 없으면 형식을 못 지킨 답이라 다음 제공자로 넘긴다
    @Test
    void nonStringOnlyArrayOrMissingKeyFallsToNextProvider() {
        ChatCompletionProvider second = enabledProvider("gemini");
        when(provider.complete(any())).thenReturn(Optional.of("{\"tags\":[1,2]}"), Optional.of("{\"answer\":\"x\"}"));
        when(second.complete(any())).thenReturn(Optional.of("{\"tags\":[\"Co-op\"]}"));
        GeminiApiService chained = new GeminiApiService(new ObjectMapper(), routerOf(provider, second));

        assertThat(chained.getGeminiTags("아무 문장")).containsExactly("Co-op");
        assertThat(chained.getGeminiTags("아무 문장")).containsExactly("Co-op");
    }

    @Test
    void noCatalogTagIsInvalidAndFallsToNextProvider() {
        ChatCompletionProvider second = enabledProvider("gemini");
        when(provider.complete(any())).thenReturn(Optional.of("{\"tags\":[\"MOBA\"]}"));
        when(second.complete(any())).thenReturn(Optional.of("{\"tags\":[\"Co-op\"]}"));
        GeminiApiService chained = new GeminiApiService(new ObjectMapper(), routerOf(provider, second));

        assertThat(chained.getGeminiTags("아무 문장")).containsExactly("Co-op");
    }

    @Test
    void parsesTagsFromObjectOutput() {
        when(provider.complete(any())).thenReturn(Optional.of("{\"tags\":[\"RPG\",\"Co-op\"]}"));

        List<String> tags = service.getGeminiTags("친구랑 즐길 협동 RPG");

        assertThat(tags).containsExactly("RPG", "Co-op");

        // 라우터로 전송된 스키마가 스왑, 오타 없이 strict 요구사항을 지키는지 구조로 검증함, 상수 자체는 참조하지 않음
        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(provider).complete(captor.capture());
        ChatRequest sent = captor.getValue();

        assertThat(sent.schemaName()).isEqualTo("tags");
        assertThat(sent.jsonSchema().get("additionalProperties")).isEqualTo(false);
        @SuppressWarnings("unchecked")
        List<Object> required = (List<Object>) sent.jsonSchema().get("required");
        assertThat(required).containsExactly("tags");

        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>) sent.jsonSchema().get("properties");
        assertThat(properties.keySet()).containsExactlyInAnyOrder("tags");
    }

    @Test
    void filtersOutNonStringElements() {
        when(provider.complete(any())).thenReturn(Optional.of("{\"tags\":[\"RPG\",123,{\"x\":1}]}"));

        List<String> tags = service.getGeminiTags("아무 문장");

        assertThat(tags).containsExactly("RPG");
    }

    @Test
    void returnsUpToTenTags() {
        List<String> twelve = SteamTagCatalog.TAGS.subList(0, 12);
        String json = "{\"tags\":[" + String.join(",", twelve.stream().map(t -> "\"" + t + "\"").toList()) + "]}";
        when(provider.complete(any())).thenReturn(Optional.of(json));

        List<String> tags = service.getGeminiTags("아무 문장");

        assertThat(tags).containsExactlyElementsOf(twelve.subList(0, 10));
    }

    @Test
    void dropsTagsOutsideCatalog() {
        when(provider.complete(any())).thenReturn(Optional.of("{\"tags\":[\"Co-op\",\"MOBA\",\"Difficult\"]}"));

        assertThat(service.getGeminiTags("아무 문장")).containsExactly("Co-op");
    }

    @Test
    void keepsVisualStyleTags() {
        when(provider.complete(any())).thenReturn(Optional.of("{\"tags\":[\"2.5D\",\"Isometric\"]}"));

        assertThat(service.getGeminiTags("2.5D 쿼터뷰 게임")).containsExactly("2.5D", "Isometric");
    }

    @Test
    void promptMapsKoreanVisualWords() {
        when(provider.complete(any())).thenReturn(Optional.empty());

        service.getGeminiTags("2.5D 게임");

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(provider).complete(captor.capture());
        assertThat(captor.getValue().user()).contains(KOREAN_VISUAL_MAPPING);
    }

    static final String KOREAN_VISUAL_MAPPING =
            "2.5D=2.5D, 쿼터뷰=Isometric, 탑다운=Top-Down, 손그림=Hand-drawn, MMO=Massively Multiplayer";

    @Test
    void promptAsksUpToTenWithoutPadding() {
        when(provider.complete(any())).thenReturn(Optional.empty());

        service.getGeminiTags("친구랑 할 게임");

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(provider).complete(captor.capture());
        assertThat(captor.getValue().user())
                .contains("up to 10")
                .contains("do not add tags just to reach 10")
                .doesNotContain("up to 5");
    }

    @Test
    void promptExamplesUseOnlyCatalogTags() {
        when(provider.complete(any())).thenReturn(Optional.empty());

        service.getGeminiTags("친구랑 할 게임");

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(provider).complete(captor.capture());
        Matcher outputs = Pattern.compile("Output: \\{\"tags\": \\[(.*?)]}").matcher(captor.getValue().user());
        int examples = 0;
        while (outputs.find()) {
            examples++;
            Matcher tag = Pattern.compile("\"([^\"]+)\"").matcher(outputs.group(1));
            while (tag.find()) {
                assertThat(SteamTagCatalog.TAGS).as("예시 정답 태그").contains(tag.group(1));
            }
        }
        assertThat(examples).isPositive();
    }

    @Test
    void promptHasDetailedExampleWithManyTags() {
        when(provider.complete(any())).thenReturn(Optional.empty());

        service.getGeminiTags("친구랑 할 게임");

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(provider).complete(captor.capture());
        Matcher outputs = Pattern.compile("Output: \\{\"tags\": \\[(.*?)]}").matcher(captor.getValue().user());
        int maxTagsInExample = 0;
        while (outputs.find()) {
            maxTagsInExample = Math.max(maxTagsInExample, outputs.group(1).split(",").length);
        }
        // 예시가 모두 3개면 자세한 문장에서도 3개 근처로 맞추는 신호가 되므로 많은 태그 예시를 하나 둠
        assertThat(maxTagsInExample).isGreaterThanOrEqualTo(6);
    }

    @Test
    void emptyRouterResultReturnsEmptyList() {
        when(provider.complete(any())).thenReturn(Optional.empty());

        assertThat(service.getGeminiTags("아무 문장")).isEmpty();
    }

    @Test
    void bareArrayOutputIsAlsoAccepted() {
        when(provider.complete(any())).thenReturn(Optional.of("[\"RPG\"]"));

        List<String> tags = service.getGeminiTags("아무 문장");

        assertThat(tags).containsExactly("RPG");
    }
}
