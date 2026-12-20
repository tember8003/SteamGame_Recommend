package SteamGame.recommend.infra.api;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import SteamGame.recommend.infra.llm.ChatCompletionRouter;
import SteamGame.recommend.infra.llm.ChatRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
public class GeminiApiService {

    // Groq strict 모드 요구사항을 따름, tags 는 required 에 포함하고 additionalProperties 는 false 로 고정함
    private static final Map<String, Object> TAGS_SCHEMA = Map.of(
            "type", "object",
            "properties", Map.of(
                    "tags", Map.of("type", "array", "items", Map.of("type", "string"))
            ),
            "required", List.of("tags"),
            "additionalProperties", false
    );

    // 자세한 요청의 의도를 빠짐없이 담으려는 상한, 짧은 요청에 개수를 채우지 않게 하는 것은 프롬프트가 맡음
    public static final int MAX_TAGS = 10;

    private final ObjectMapper objectMapper;
    private final ChatCompletionRouter router;

    public GeminiApiService(ObjectMapper objectMapper, ChatCompletionRouter router) {
        this.objectMapper = objectMapper;
        this.router = router;
    }

    public List<String> getGeminiTags(String input) {

        ChatRequest req = new ChatRequest(
                "You extract Steam tags as JSON.",
                buildPrompt(input),
                "tags",
                TAGS_SCHEMA,
                1,
                1024
        );

        return router.complete(req, this::parseTags).orElse(Collections.emptyList());
    }

    // 빈 태그 배열은 고를 태그가 없다는 정상 답이라 멈추고, 목록 밖 태그만 있거나 배열이 없으면 다음 제공자를 부르게 함
    // 빈 답까지 넘기면 모호한 문장마다 유료 제공자가 불려 하루 상한이 쉽게 닳음
    private Optional<List<String>> parseTags(String content) {
        try {
            JsonNode root = parseTagsRoot(content);
            JsonNode tagsNode = root.isArray() ? root : root.path("tags");
            if (!tagsNode.isArray()) {
                return Optional.empty();
            }

            if (tagsNode.isEmpty()) {
                return Optional.of(List.of());
            }
            List<String> tags = new ArrayList<>();
            for (JsonNode item : tagsNode) {
                if (item.isString()) {
                    tags.add(item.asString());
                }
            }
            List<String> sanitized = SteamTagCatalog.sanitize(tags, MAX_TAGS);
            return sanitized.isEmpty() ? Optional.empty() : Optional.of(sanitized);
        } catch (Exception e) {
            // 예외 메시지에 모델 출력 조각이 들어 있을 수 있어 종류만 남김
            log.warn("태그 응답을 해석하지 못함: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    // 마크다운 펜스나 설명 문구로 감싸진 Gemini 폴백 응답도 견디도록 함, 곧바로 파싱이 되지 않거나 배열도 tags 를 가진 객체도 아니면
    // 본문에서 첫 JSON 객체나 배열을 정규식으로 추출해 재파싱함
    private JsonNode parseTagsRoot(String content) throws Exception {
        try {
            JsonNode root = objectMapper.readTree(content);
            if (root.isArray() || root.has("tags")) {
                return root;
            }
        } catch (Exception ignored) {
            // 아래 정규식 재추출로 넘어감
        }

        Matcher m = Pattern.compile("\\{.*\\}|\\[.*\\]", Pattern.DOTALL).matcher(content);
        if (m.find()) {
            return objectMapper.readTree(m.group());
        }
        throw new IllegalArgumentException("Gemini tags 응답에서 JSON 을 찾지 못함");
    }

    private String buildPrompt(String input) {
        return """
        Analyze the following sentence and extract up to 10 related tags from the tag list below. Include only as many tags as the sentence clearly supports; do not add tags just to reach 10. Output a single JSON object of the form {"tags": ["Tag1", "Tag2"]}, output nothing else (no markdown fence). When the sentence is in Korean, map Korean genre words to the closest English tag (e.g. 공포=Horror, 호러=Horror, 협동=Co-op, 좀비=Zombies, 로그라이크=Roguelike, 액션=Action, 생존=Survival, %s).

        Tag list:
        %s

        Example 1:
        Input sentence: Games like League of Legends
        Output: {"tags": ["Multiplayer", "Strategy", "Action"]}

        Example 2:
        Input sentence: Recommend roguelike games that I can enjoy with friends
        Output: {"tags": ["Roguelike", "Multiplayer", "Co-op"]}

        Example 3:
        Input sentence: Emotional story games I can play alone quietly and immersively
        Output: {"tags": ["Singleplayer", "Story Rich", "Adventure"]}

        Example 4:
        Input sentence: Pixel graphics roguelike games good for Steam Deck
        Output: {"tags": ["Pixel Graphics", "Roguelike", "Singleplayer"]}

        Example 5:
        Input sentence: Cozy farming sim where I build a house, craft tools and explore with a friend online, cute pixel art
        Output: {"tags": ["Simulation", "Building", "Crafting", "Exploration", "Online Co-Op", "Cute", "Pixel Graphics"]}

        Example 6:
        Input sentence: Challenging games I can play all night with friends
        Output: {"tags": ["Co-op", "Multiplayer", "Roguelike"]}

        Extract tags from the Steam tag list in this manner and output them.

        Input sentence: %s
        Output:
        """.formatted(SteamTagCatalog.KOREAN_VISUAL_MAPPING, SteamTagCatalog.TAGS_JSON, input);
    }
}
