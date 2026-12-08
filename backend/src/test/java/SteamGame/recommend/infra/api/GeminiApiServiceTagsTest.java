package SteamGame.recommend.infra.api;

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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GeminiApiServiceTagsTest {

    ChatCompletionRouter router;
    GeminiApiService service;

    @BeforeEach
    void setUp() {
        router = mock(ChatCompletionRouter.class);
        service = new GeminiApiService(new ObjectMapper(), router);
    }

    @Test
    void parsesTagsFromObjectOutput() {
        when(router.complete(any())).thenReturn(Optional.of("{\"tags\":[\"RPG\",\"Co-op\"]}"));

        List<String> tags = service.getGeminiTags("친구랑 즐길 협동 RPG");

        assertThat(tags).containsExactly("RPG", "Co-op");

        // 라우터로 전송된 스키마가 스왑, 오타 없이 strict 요구사항을 지키는지 구조로 검증함, 상수 자체는 참조하지 않음
        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(router).complete(captor.capture());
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
        when(router.complete(any())).thenReturn(Optional.of("{\"tags\":[\"RPG\",123,{\"x\":1}]}"));

        List<String> tags = service.getGeminiTags("아무 문장");

        assertThat(tags).containsExactly("RPG");
    }

    @Test
    void returnsUpToTenTags() {
        List<String> twelve = SteamTagCatalog.TAGS.subList(0, 12);
        String json = "{\"tags\":[" + String.join(",", twelve.stream().map(t -> "\"" + t + "\"").toList()) + "]}";
        when(router.complete(any())).thenReturn(Optional.of(json));

        List<String> tags = service.getGeminiTags("아무 문장");

        assertThat(tags).containsExactlyElementsOf(twelve.subList(0, 10));
    }

    @Test
    void dropsTagsOutsideCatalog() {
        when(router.complete(any())).thenReturn(Optional.of("{\"tags\":[\"Co-op\",\"MOBA\",\"Difficult\"]}"));

        assertThat(service.getGeminiTags("아무 문장")).containsExactly("Co-op");
    }

    @Test
    void promptAsksUpToTenWithoutPadding() {
        when(router.complete(any())).thenReturn(Optional.empty());

        service.getGeminiTags("친구랑 할 게임");

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(router).complete(captor.capture());
        assertThat(captor.getValue().user())
                .contains("up to 10")
                .contains("do not add tags just to reach 10")
                .doesNotContain("up to 5");
    }

    @Test
    void promptExamplesUseOnlyCatalogTags() {
        when(router.complete(any())).thenReturn(Optional.empty());

        service.getGeminiTags("친구랑 할 게임");

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(router).complete(captor.capture());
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
        when(router.complete(any())).thenReturn(Optional.empty());

        service.getGeminiTags("친구랑 할 게임");

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(router).complete(captor.capture());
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
        when(router.complete(any())).thenReturn(Optional.empty());

        assertThat(service.getGeminiTags("아무 문장")).isEmpty();
    }

    @Test
    void bareArrayOutputIsAlsoAccepted() {
        when(router.complete(any())).thenReturn(Optional.of("[\"RPG\"]"));

        List<String> tags = service.getGeminiTags("아무 문장");

        assertThat(tags).containsExactly("RPG");
    }
}
