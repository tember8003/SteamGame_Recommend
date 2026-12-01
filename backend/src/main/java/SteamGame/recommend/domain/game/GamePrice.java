package SteamGame.recommend.domain.game;

import SteamGame.recommend.domain.game.entity.Game;

import java.time.Instant;

// 한 통화로 본 게임의 지금 가격, 카드 응답과 추천 이유가 같은 판정을 쓰게 한곳에 모음
// 금액 단위는 저장값 그대로 통화의 1/100 이다(달러는 센트, 원은 ₩1 이 100)
// originalCents 는 지금 할인 중일 때만 값이 있음, 종료 시각이 지난 할인은 다음 수집 전이라도 원래 가격으로 되돌림
public record GamePrice(Integer finalCents, Integer originalCents, Instant saleEndsAt) {

    public enum Currency { USD, KRW }

    public static GamePrice of(Game game, Currency currency, Instant now) {
        boolean krw = currency == Currency.KRW;
        Integer price = krw ? game.getPriceKrw() : game.getPrice();
        Integer original = krw ? game.getOriginalPriceKrw() : game.getOriginalPrice();
        // 두 통화의 할인은 따로 수집되므로 종료 시각도 통화별 칸을 씀
        java.time.OffsetDateTime end = krw ? game.getDiscountEndAtKrw() : game.getDiscountEndAt();
        Instant endAt = end == null ? null : end.toInstant();

        if (original == null) {
            return new GamePrice(price, null, null);
        }
        if (endAt != null && !endAt.isAfter(now)) {
            return new GamePrice(original, null, null);
        }
        return new GamePrice(price, original, endAt);
    }

    public boolean onSale() {
        return originalCents != null && finalCents != null;
    }

    // 스팀 표시처럼 반올림한 할인율, 할인 중이 아니거나 반올림해 0% 면 null 이라 '-0%' 를 보이지 않음
    public Integer discountPct() {
        if (!onSale() || originalCents <= 0) {
            return null;
        }
        int pct = (int) Math.round(100.0 - finalCents * 100.0 / originalCents);
        return pct > 0 ? pct : null;
    }
}
