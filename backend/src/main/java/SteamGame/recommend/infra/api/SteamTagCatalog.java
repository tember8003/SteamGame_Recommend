package SteamGame.recommend.infra.api;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

// AI 가 고를 수 있는 Steam 태그 목록, 태그 추출과 조건 추출이 같은 목록을 쓰게 한곳에 둔다
public final class SteamTagCatalog {

    public static final List<String> TAGS = List.of(
            "2D", "3D", "RPG", "Action", "Roguelike", "Adventure", "Casual", "Indie", "Strategy", "Simulation",
            "Multiplayer", "Singleplayer", "Co-op", "Early Access", "Open World", "Story Rich", "Puzzle", "Platformer",
            "Shooter", "FPS", "Third Person", "VR", "Fantasy", "Sci-fi", "Horror", "Survival", "Anime", "Visual Novel",
            "Pixel Graphics", "Turn-Based", "Card Game", "Sandbox", "Building", "Crafting", "Mystery", "Comedy", "Dark",
            "Gore", "Violent", "Cute", "Psychological Horror", "Detective", "Zombies", "Online Co-Op", "Hack and Slash",
            "Fighting", "Beat 'em up", "Bullet Hell", "Side Scroller", "Roguelite", "Action RPG",
            "Action-Adventure", "Massively Multiplayer", "JRPG", "Dungeon Crawler", "Match 3", "Sports", "Racing",
            "First-Person", "Third-Person Shooter", "Rhythm", "Music", "Management", "Clicker", "Tactical", "Stealth",
            "Exploration", "2.5D", "Isometric", "Top-Down", "Hand-drawn"
    );

    // 그래픽과 시점을 뜻하는 한국어 표현, 태그 추출과 조건 추출 프롬프트가 같은 대응표를 쓴다
    public static final String KOREAN_VISUAL_MAPPING =
            "2.5D=2.5D, 쿼터뷰=Isometric, 탑다운=Top-Down, 손그림=Hand-drawn, MMO=Massively Multiplayer";

    // 태그 추출과 조건 추출 프롬프트가 같은 목록 문자열을 쓰게 미리 만들어 둠
    public static final String TAGS_JSON = TAGS.stream()
            .map(t -> "\"" + t + "\"")
            .collect(Collectors.joining(", ", "[", "]"));

    // 모델이 대소문자를 바꿔 답해도 목록 값으로 맞추려고 소문자 키로 찾는다
    private static final Map<String, String> BY_LOWER = TAGS.stream()
            .collect(Collectors.toUnmodifiableMap(t -> t.toLowerCase(Locale.ROOT), Function.identity()));

    private SteamTagCatalog() {
    }

    public static Optional<String> canonical(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_LOWER.get(raw.trim().toLowerCase(Locale.ROOT)));
    }

    // 목록 밖 태그는 모델이 지어낸 값이라 버리고, 같은 태그가 두 번 오면 한 번만 남긴다
    public static List<String> sanitize(List<String> raw, int max) {
        Set<String> kept = new LinkedHashSet<>();
        if (raw == null || max <= 0) {
            return new ArrayList<>(kept);
        }
        for (String tag : raw) {
            canonical(tag).ifPresent(kept::add);
            if (kept.size() >= max) {
                break;
            }
        }
        return new ArrayList<>(kept);
    }
}
