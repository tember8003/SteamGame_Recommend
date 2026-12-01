package SteamGame.recommend.infra.crawler.dto;

import java.time.Instant;

// 원화 패스에서 게임 하나의 가격, 단위는 원의 1/100 이고 originalPrice 와 discountEndAt 은 할인 중일 때만 값이 있음
public record PriceOffer(long appid, boolean isFree, Integer price, Integer originalPrice, Instant discountEndAt) {
}
