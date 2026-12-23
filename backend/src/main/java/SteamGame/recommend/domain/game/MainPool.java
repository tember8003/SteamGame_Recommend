package SteamGame.recommend.domain.game;

// 기존 추천 흐름이 고르는 게임의 범위, 리뷰 3~49개 게임은 같은 games 표에 있지만 덜 알려진 인디 칸만 씀
// 두 값이 맞물려 있어 설정으로 빼지 않음, 따로 바뀌면 어느 쪽에도 안 나오거나 양쪽에 다 나오는 게임이 생김
public final class MainPool {

    public static final int MIN_REVIEWS = 50;
    public static final int INDIE_MIN_REVIEWS = 3;

    // 요청의 최소 리뷰 수가 0 까지 들어오므로 SQL 에서 하한을 강제함, 어노테이션 쿼리에 이어 붙이려고 컴파일 상수로 둠
    public static final String REVIEW_FLOOR = "GREATEST(:review, " + MIN_REVIEWS + ")";

    private MainPool() {}
}
