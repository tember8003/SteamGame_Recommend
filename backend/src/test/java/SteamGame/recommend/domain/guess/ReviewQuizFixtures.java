package SteamGame.recommend.domain.guess;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

public final class ReviewQuizFixtures {
    public static final JsonMapper JSON = JsonMapper.builder().build();

    public static ObjectNode item(long appid, long reviewId) {
        ObjectNode n = JSON.createObjectNode();
        n.put("schema", 1).put("batchId", "rq-20261211").put("appid", appid)
                .put("decision", "APPROVED").put("approvedAt", "2026-12-11T10:00:00Z")
                .put("fetchedAt", "2026-12-11T09:00:00Z").put("reviewModel", "qwen3:4b")
                .put("reviewPromptVersion", "judge-v1").put("translationModel", "qwen3:4b")
                .put("translationPromptVersion", "translate-v1");
        n.putObject("checks").put("deterministic", "PASS").put("model", "SUITABLE").put("translation", "PASS");
        review(n.putObject("positive"), reviewId, true, "Excellent puzzles", "훌륭한 퍼즐");
        review(n.putObject("negative"), reviewId + 1, false, "Tedious puzzles", "지루한 퍼즐");
        return n;
    }

    private static void review(ObjectNode n, long id, boolean up, String text, String ko) {
        n.put("reviewId", Long.toString(id)).put("language", "english").put("votedUp", up)
                .put("createdAt", "2025-01-01T00:00:00Z").put("text", text).put("textKo", ko)
                .put("textSha256", hash(text)).put("textKoSha256", hash(ko));
    }

    public static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { throw new AssertionError(e); }
    }
}
