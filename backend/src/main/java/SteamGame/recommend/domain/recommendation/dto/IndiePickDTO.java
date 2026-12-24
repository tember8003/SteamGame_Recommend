package SteamGame.recommend.domain.recommendation.dto;

import java.math.BigDecimal;

// 비슷한 게임 추천 아래에 붙는 덜 알려진 인디 칸 항목, 게임 카드와 리뷰 배지 값을 함께 담음
public record IndiePickDTO(SteamAppDTO game, int totalReviews, BigDecimal positiveRating) {
}
