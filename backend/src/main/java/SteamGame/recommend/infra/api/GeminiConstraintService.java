package SteamGame.recommend.infra.api;

import SteamGame.recommend.domain.recommendation.dto.ParsedConstraints;
import SteamGame.recommend.infra.llm.ChatCompletionRouter;
import SteamGame.recommend.infra.llm.ChatRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 자연어 한 줄을 채팅 라우터로 파싱해 구조화 제약(ParsedConstraints)으로 변환한다
 * 실제 제공자 선택, 재시도, 폴백은 ChatCompletionRouter 아래쪽(GroqChatProvider, GeminiChatProvider)에서 처리함
 */
@Slf4j
@Service
public class GeminiConstraintService {

    // includeTags 와 excludeTags 는 태그 추출과 같은 목록 안에서만 고르도록 프롬프트에 그대로 노출함
    private static final List<String> TAG_LIST = SteamTagCatalog.TAGS;

    private static final String TAG_LIST_TEXT = SteamTagCatalog.TAGS_JSON;

    // 포함 태그가 너무 많으면 SQL 교집합이 급격히 비므로 핵심 태그 3개까지만 받는다
    private static final int MAX_INCLUDE_TAGS = 3;

    // Groq strict 모드 요구사항을 따름, 모든 프로퍼티는 required 에 포함하고 additionalProperties 는 false 로 고정함
    // nullable 값은 type 을 union([타입, "null"]) 으로 표현함
    private static final Map<String, Object> CONSTRAINT_SCHEMA = Map.of(
            "type", "object",
            "properties", Map.of(
                    "players", Map.of("type", List.of("integer", "null")),
                    "budgetUsd", Map.of("type", List.of("integer", "null")),
                    "needsCoop", Map.of("type", List.of("boolean", "null")),
                    "moodText", Map.of("type", List.of("string", "null")),
                    "includeTags", Map.of("type", "array", "items", Map.of("type", "string")),
                    "excludeTags", Map.of("type", "array", "items", Map.of("type", "string"))
            ),
            "required", List.of("players", "budgetUsd", "needsCoop", "moodText", "includeTags", "excludeTags"),
            "additionalProperties", false
    );

    private static final List<String> CONSTRAINT_KEYS = List.of(
            "players", "budgetUsd", "needsCoop", "moodText", "includeTags", "excludeTags");

    private final ObjectMapper objectMapper;
    private final ChatCompletionRouter router;

    public GeminiConstraintService(ObjectMapper objectMapper, ChatCompletionRouter router) {
        this.objectMapper = objectMapper;
        this.router = router;
    }

    // 자연어 한 줄을 구조화 제약으로 바꾸며 빈 입력이거나 파싱 중 하나라도 실패하면 null 을 반환한다
    public ParsedConstraints parseConstraints(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return null;
        }

        ChatRequest req = new ChatRequest(
                "You extract structured constraints as JSON.",
                buildPrompt(rawText),
                "constraints",
                CONSTRAINT_SCHEMA,
                0,
                1024
        );

        return router.complete(req, this::parse).orElse(null);
    }

    // 조건이 없는 문장의 모든 값이 null 인 답과 빈 객체는 정상이라 유효로 봄
    // 다른 키만 있는 객체는 질문과 무관한 답이라 다음 제공자를 부르게 함
    private Optional<ParsedConstraints> parse(String content) {
        try {
            Matcher m = Pattern.compile("\\{.*\\}", Pattern.DOTALL).matcher(content);
            if (!m.find()) {
                return Optional.empty();
            }
            JsonNode node = objectMapper.readTree(m.group());
            if (!node.isObject() || (!node.isEmpty() && CONSTRAINT_KEYS.stream().noneMatch(node::has))) {
                return Optional.empty();
            }
            return Optional.of(toParsedConstraints(node));
        } catch (Exception e) {
            // 예외 메시지에 모델 출력 조각이 들어 있을 수 있어 종류만 남김
            log.warn("조건 응답을 해석하지 못함: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private String buildPrompt(String input) {
        return """
        Analyze the following sentence and extract these fields as a single JSON object, output nothing else (no markdown fence, no explanation).

        Fields:
        - players: integer, how many people are playing together (null if not mentioned)
        - budgetUsd: integer, budget in US dollars (null if not mentioned)
        - needsCoop: boolean, whether cooperative play is required (null if not mentioned)
        - moodText: string, a short phrase describing the desired mood, vibe, or atmosphere (null if not mentioned)
        - includeTags: array of up to 3 strings picked only from the tag list below, explicit genre, perspective, visual style, or gameplay tags the user specifically wants (empty array if none; do not add generic tags like Indie or Singleplayer unless explicitly requested)
        - excludeTags: array of strings picked only from the tag list below, tags to exclude (empty array if none)

        Tag list:
        %s

        For includeTags and excludeTags, when the sentence is in Korean, map Korean genre and visual words to the closest English tag above (e.g. 공포=Horror, 호러=Horror, 협동=Co-op, 좀비=Zombies, 잔인=Gore, 로그라이크=Roguelike, 퍼즐=Puzzle, %s).

        Examples:
        Input sentence: 친구 3명이랑 20달러 이하 협동, 호러 빼줘
        Output: {"players":3,"budgetUsd":20,"needsCoop":true,"moodText":null,"includeTags":[],"excludeTags":["Horror"]}
        Input sentence: 2.5D 기반의 편안한 게임
        Output: {"players":null,"budgetUsd":null,"needsCoop":null,"moodText":"편안한","includeTags":["2.5D"],"excludeTags":[]}

        Input sentence: %s
        Output:
        """.formatted(TAG_LIST_TEXT, SteamTagCatalog.KOREAN_VISUAL_MAPPING, input);
    }

    private ParsedConstraints toParsedConstraints(JsonNode node) {
        return new ParsedConstraints(
                asIntOrNull(node, "players"),
                asIntOrNull(node, "budgetUsd"),
                asBooleanOrNull(node, "needsCoop"),
                asTextOrNull(node, "moodText"),
                asSanitizedTagsOrNull(node, "includeTags", MAX_INCLUDE_TAGS),
                asSanitizedTagsOrNull(node, "excludeTags", TAG_LIST.size())
        );
    }

    // 타입이 어긋난 값(예: 문자열 "twenty")은 asInt() 가 0 으로 조용히 뭉개므로 숫자 노드일 때만 변환한다
    private Integer asIntOrNull(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return (v.isMissingNode() || v.isNull() || !v.isNumber()) ? null : v.asInt();
    }

    // 타입이 어긋난 값은 asBoolean() 이 false 로 조용히 뭉개므로 불리언 노드일 때만 변환한다
    private Boolean asBooleanOrNull(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return (v.isMissingNode() || v.isNull() || !v.isBoolean()) ? null : v.asBoolean();
    }

    private String asTextOrNull(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return (v.isMissingNode() || v.isNull()) ? null : v.asString();
    }

    // 태그 추출과 같은 규칙으로 목록 밖 값은 버리고 대소문자를 목록 값으로 맞춘다, 필드 자체가 없으면 null 로 둔다
    private List<String> asSanitizedTagsOrNull(JsonNode node, String field, int max) {
        JsonNode v = node.path(field);
        if (v.isMissingNode() || v.isNull() || !v.isArray()) {
            return null;
        }
        List<String> raw = new ArrayList<>();
        for (JsonNode item : v) {
            if (item.isString()) {
                raw.add(item.asString());
            }
        }
        return SteamTagCatalog.sanitize(raw, max);
    }
}
