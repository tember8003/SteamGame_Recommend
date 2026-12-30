package SteamGame.recommend.infra.api;

import SteamGame.recommend.domain.recommendation.dto.ParsedConstraints;
import SteamGame.recommend.infra.llm.ChatCompletionProvider;
import SteamGame.recommend.infra.llm.ChatRequest;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GeminiConstraintServiceTest {

    // 진짜 라우터에 가짜 제공자를 붙여 응답 해석 코드까지 실제로 돌게 한다
    ChatCompletionProvider provider;
    GeminiConstraintService service;

    @BeforeEach
    void setUp() {
        provider = GeminiApiServiceTagsTest.enabledProvider("groq");
        service = new GeminiConstraintService(new ObjectMapper(), GeminiApiServiceTagsTest.routerOf(provider));
    }

    @Test
    void allNullConstraintsAreValidAndStopChain() {
        ChatCompletionProvider second = GeminiApiServiceTagsTest.enabledProvider("gemini");
        when(provider.complete(any())).thenReturn(Optional.of(
                "{\"players\":null,\"budgetUsd\":null,\"needsCoop\":null,\"moodText\":null,\"excludeTags\":[]}"));
        GeminiConstraintService chained = new GeminiConstraintService(new ObjectMapper(),
                GeminiApiServiceTagsTest.routerOf(provider, second));

        ParsedConstraints pc = chained.parseConstraints("아무거나");

        assertThat(pc).isNotNull();
        assertThat(pc.players()).isNull();
        assertThat(pc.excludeTags()).isEmpty();
        verify(second, never()).complete(any());
    }

    @Test
    void missingNullKeysAreStillValid() {
        // Gemini 는 스키마를 강제하지 않아 null 인 키를 빼고 답하기도 한다, 이것까지 실패로 보면 유료 제공자를 불필요하게 부른다
        when(provider.complete(any())).thenReturn(Optional.of("{\"players\":2}"));

        ParsedConstraints pc = service.parseConstraints("둘이서");

        assertThat(pc.players()).isEqualTo(2);
        assertThat(pc.budgetUsd()).isNull();
    }

    // 스키마를 강제하지 않는 Gemini 는 조건이 없는 문장에 null 키를 모두 빼고 빈 객체로 답하기도 한다
    @Test
    void emptyObjectMeansNoConstraints() {
        ChatCompletionProvider second = GeminiApiServiceTagsTest.enabledProvider("gemini");
        when(provider.complete(any())).thenReturn(Optional.of("{}"));
        GeminiConstraintService chained = new GeminiConstraintService(new ObjectMapper(),
                GeminiApiServiceTagsTest.routerOf(provider, second));

        ParsedConstraints pc = chained.parseConstraints("아무거나");

        assertThat(pc).isNotNull();
        assertThat(pc.players()).isNull();
        verify(second, never()).complete(any());
    }

    @Test
    void objectWithoutAnyConstraintKeyIsInvalidAndFallsToNextProvider() {
        ChatCompletionProvider second = GeminiApiServiceTagsTest.enabledProvider("gemini");
        when(provider.complete(any())).thenReturn(Optional.of("{\"answer\":\"sure\"}"));
        when(second.complete(any())).thenReturn(Optional.of("{\"players\":3}"));
        GeminiConstraintService chained = new GeminiConstraintService(new ObjectMapper(),
                GeminiApiServiceTagsTest.routerOf(provider, second));

        assertThat(chained.parseConstraints("셋이서").players()).isEqualTo(3);
    }

    @Test
    void parsesJsonObjectFromRouterOutput() {
        when(provider.complete(any())).thenReturn(Optional.of(
                "{\"players\":3,\"budgetUsd\":20,\"needsCoop\":true,\"moodText\":\"왁자지껄 협동\",\"includeTags\":[\"2.5D\"],\"excludeTags\":[\"Horror\"]}"
        ));

        ParsedConstraints pc = service.parseConstraints("친구 3명이랑 20달러 이하 2.5D 협동, 호러 빼줘");

        assertThat(pc.players()).isEqualTo(3);
        assertThat(pc.budgetUsd()).isEqualTo(20);
        assertThat(pc.needsCoop()).isTrue();
        assertThat(pc.moodText()).isEqualTo("왁자지껄 협동");
        assertThat(pc.includeTags()).containsExactly("2.5D");
        assertThat(pc.excludeTags()).containsExactly("Horror");

        // 라우터로 전송된 스키마가 스왑, 오타 없이 strict 요구사항을 지키는지 구조로 검증함, 상수 자체는 참조하지 않음
        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(provider).complete(captor.capture());
        ChatRequest sent = captor.getValue();

        assertThat(sent.schemaName()).isEqualTo("constraints");
        assertThat(sent.jsonSchema().get("additionalProperties")).isEqualTo(false);

        List<String> expectedFields = List.of(
                "players", "budgetUsd", "needsCoop", "moodText", "includeTags", "excludeTags");
        @SuppressWarnings("unchecked")
        List<Object> required = (List<Object>) sent.jsonSchema().get("required");
        assertThat(required).containsExactlyElementsOf(expectedFields);

        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>) sent.jsonSchema().get("properties");
        assertThat(properties.keySet()).containsExactlyInAnyOrderElementsOf(expectedFields);
    }

    @Test
    void includeTagsFiltersUnknownNormalizesCaseAndCapsAtThree() {
        when(provider.complete(any())).thenReturn(Optional.of(
                "{\"players\":null,\"budgetUsd\":null,\"needsCoop\":null,\"moodText\":\"편안한\",\"includeTags\":[\"2.5d\",\"NotARealTag\",\"puzzle\",\"2.5D\",\"roguelike\",\"action\"],\"excludeTags\":[]}"
        ));

        ParsedConstraints pc = service.parseConstraints("2.5D 퍼즐 로그라이크 액션 편안한 게임");

        assertThat(pc.includeTags()).containsExactly("2.5D", "Puzzle", "Roguelike");
    }

    @Test
    void promptIncludesIncludeTagsGuidanceAndExample() {
        when(provider.complete(any())).thenReturn(Optional.empty());

        service.parseConstraints("2.5D 기반의 편안한 게임");

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(provider).complete(captor.capture());
        assertThat(captor.getValue().user()).contains("includeTags").contains("2.5D 기반의 편안한 게임");
    }

    @Test
    void emptyRouterResultReturnsNull() {
        when(provider.complete(any())).thenReturn(Optional.empty());

        assertThat(service.parseConstraints("아무거나")).isNull();
    }

    @Test
    void returnsNullOnMalformed() {
        when(provider.complete(any())).thenReturn(Optional.of("not json"));

        assertThat(service.parseConstraints("아무거나")).isNull();
    }

    @Test
    void unknownExtraFieldFromModelIsIgnored() {
        // 스키마에서 뺀 필드를 모델이 그래도 내보내도 파싱이 깨지지 않아야 한다
        when(provider.complete(any())).thenReturn(Optional.of(
                "{\"players\":2,\"budgetUsd\":null,\"sessionLength\":\"SHORT\",\"needsCoop\":null,\"moodText\":null,\"excludeTags\":[]}"
        ));

        ParsedConstraints pc = service.parseConstraints("아무 텍스트");

        assertThat(pc.players()).isEqualTo(2);
        assertThat(pc.excludeTags()).isEmpty();
    }

    @Test
    void schemaAndPromptNoLongerMentionSessionLength() {
        when(provider.complete(any())).thenReturn(Optional.empty());

        service.parseConstraints("짧게 즐길 게임");

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(provider).complete(captor.capture());
        ChatRequest sent = captor.getValue();
        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>) sent.jsonSchema().get("properties");
        assertThat(properties).doesNotContainKey("sessionLength");
        assertThat(sent.jsonSchema().get("required").toString()).doesNotContain("sessionLength");
        assertThat(sent.user()).doesNotContain("sessionLength");
    }

    @Test
    void promptMapsKoreanVisualWords() {
        when(provider.complete(any())).thenReturn(Optional.empty());

        service.parseConstraints("2.5D 는 빼줘");

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(provider).complete(captor.capture());
        assertThat(captor.getValue().user()).contains(GeminiApiServiceTagsTest.KOREAN_VISUAL_MAPPING);
    }

    @Test
    void excludeTagsFiltersOutValuesNotInTagList() {
        when(provider.complete(any())).thenReturn(Optional.of(
                "{\"players\":null,\"budgetUsd\":null,\"needsCoop\":null,\"moodText\":null,\"excludeTags\":[\"Horror\",\"NotARealTag\"]}"
        ));

        ParsedConstraints pc = service.parseConstraints("호러 말고 이상한태그도 빼줘");

        assertThat(pc.excludeTags()).containsExactly("Horror");
    }

    @Test
    void excludeTagsIgnoreCaseAndDeduplicate() {
        when(provider.complete(any())).thenReturn(Optional.of(
                "{\"players\":null,\"budgetUsd\":null,\"needsCoop\":null,\"moodText\":null,\"excludeTags\":[\"horror\",\"co-op\",\"Horror\"]}"
        ));

        ParsedConstraints pc = service.parseConstraints("공포랑 협동 빼줘");

        assertThat(pc.excludeTags()).containsExactly("Horror", "Co-op");
    }

    @Test
    void wrongTypedFieldsAreAbsorbedToNullInsteadOfCoerced() {
        when(provider.complete(any())).thenReturn(Optional.of(
                "{\"players\":\"three\",\"budgetUsd\":\"twenty\",\"needsCoop\":\"yes\",\"moodText\":null,\"excludeTags\":[]}"
        ));

        ParsedConstraints pc = service.parseConstraints("타입이 이상한 응답");

        assertThat(pc.players()).isNull();
        assertThat(pc.budgetUsd()).isNull();
        assertThat(pc.needsCoop()).isNull();
    }

    @Test
    void blankInput_returnsNullWithoutCallingRouter() {
        assertThat(service.parseConstraints("")).isNull();
        assertThat(service.parseConstraints(null)).isNull();
        verify(provider, never()).complete(any());
    }
}
