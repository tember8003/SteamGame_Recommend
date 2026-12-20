package SteamGame.recommend.infra.api;

import SteamGame.recommend.domain.ops.AiUsageRecorder;
import SteamGame.recommend.infra.llm.ChatCompletionRouter;
import SteamGame.recommend.infra.llm.GroqChatProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// 실제 Groq 를 불러 한국어 문장이 기대한 Steam 태그로 잡히는지 잰다, 비용이 들어 CI 에서는 건너뛰고 직접 켤 때만 돈다
// 실행: LIVE_AI_EVAL=true, GROQ_API_KEY 를 셸에만 넣고 ./gradlew test --tests '*LiveTagMatchingEvalTest'
// temperature 1 이라 같은 문장도 답이 달라서 문장마다 여러 번 불러 비율로 본다
@EnabledIfEnvironmentVariable(named = "LIVE_AI_EVAL", matches = "true")
class LiveTagMatchingEvalTest {

    static final int RUNS = 3;
    static final int NEED = 2;
    // Groq 무료 한도는 분당 토큰 8K 라 프롬프트 한 번(약 1.2K)을 분당 5회 안쪽으로 부른다(2.5초 간격은 429)
    static final long PAUSE_MS = 12_000;
    static final long RATE_LIMIT_WAIT_MS = 60_000;

    record Case(String sentence, String expected) {}

    static final List<Case> CASES = List.of(
            new Case("2.5D 게임 추천해줘", "2.5D"),
            new Case("2.5D 횡스크롤 액션", "2.5D"),
            new Case("쿼터뷰 RPG", "Isometric"),
            new Case("탑다운 슈팅 게임", "Top-Down"),
            new Case("손그림 느낌의 동화 같은 게임", "Hand-drawn"),
            new Case("MMO 하고 싶어", "Massively Multiplayer"),
            new Case("친구랑 하는 로그라이크", "Roguelike"),
            new Case("무서운 좀비 생존", "Zombies")
    );

    @Test
    void koreanSentencesMapToExpectedTags() throws InterruptedException {
        String key = System.getenv("GROQ_API_KEY");
        assertThat(key).as("GROQ_API_KEY").isNotBlank();
        ObjectMapper objectMapper = new ObjectMapper();
        GroqChatProvider groq = new GroqChatProvider(objectMapper, WebClient.builder(), key,
                "https://api.groq.com/openai/v1/chat/completions", "openai/gpt-oss-20b", 20_000);
        GeminiApiService service = new GeminiApiService(objectMapper,
                new ChatCompletionRouter(List.of(groq), AiUsageRecorder.NOOP, 30_000));

        List<String> failed = new ArrayList<>();
        StringBuilder table = new StringBuilder("\n== AI 태그 매칭 결과\n");
        for (Case c : CASES) {
            int hits = 0;
            List<List<String>> answers = new ArrayList<>();
            for (int i = 0; i < RUNS; i++) {
                List<String> tags = callWithOneRetry(service, c.sentence());
                answers.add(tags);
                if (tags.contains(c.expected())) {
                    hits++;
                }
                Thread.sleep(PAUSE_MS);
            }
            boolean ok = hits >= NEED;
            if (!ok) {
                failed.add(c.sentence() + " -> " + c.expected());
            }
            table.append(ok ? "PASS " : "FAIL ").append(hits).append('/').append(RUNS)
                    .append("  ").append(c.sentence()).append("  기대 ").append(c.expected())
                    .append("  답 ").append(answers).append('\n');
        }
        System.out.println(table);
        assertThat(failed).as("기대 태그가 %d번 중 %d번 미만인 문장", RUNS, NEED).isEmpty();
    }

    // 분당 한도에 걸리면 한도가 풀릴 때까지 쉬고 한 번만 다시 부른다, 두 번째도 걸리면 그대로 실패로 남긴다
    static List<String> callWithOneRetry(GeminiApiService service, String sentence) throws InterruptedException {
        try {
            return service.getGeminiTags(sentence);
        } catch (ResponseStatusException e) {
            if (e.getStatusCode().value() != 429) {
                throw e;
            }
            System.out.println("429, " + RATE_LIMIT_WAIT_MS / 1000 + "초 쉬고 다시: " + sentence);
            Thread.sleep(RATE_LIMIT_WAIT_MS);
            return service.getGeminiTags(sentence);
        }
    }
}
