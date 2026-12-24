package SteamGame.recommend.infra.embedding;

import java.math.BigDecimal;

// 인디 칸 최근접 조회가 돌려주는 후보 한 건, 게임 본문은 무작위로 고른 3건만 따로 읽음
public record IndieHit(long appid, int totalReviews, BigDecimal positivePercentage) {
}
