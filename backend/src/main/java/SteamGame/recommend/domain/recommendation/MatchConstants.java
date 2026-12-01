package SteamGame.recommend.domain.recommendation;

import java.util.List;

public final class MatchConstants {
    private MatchConstants() {}
    // 코옵, 멀티 계열 태그, 이 중 하나라도 있으면 2인 이상 협동 가능으로 본다
    public static final List<String> COOP_TAGS = List.of(
            "Co-op", "Online Co-Op", "Local Co-Op", "Multiplayer", "Local Multiplayer", "MMO");
    // 숨은 명작 기준, 리뷰가 이 수 이하이면서 긍정 비율이 이 값 이상인 게임
    public static final int HIDDEN_GEM_MAX_REVIEWS = 2000;
    public static final int HIDDEN_GEM_MIN_POSITIVE = 90;
}
