package SteamGame.recommend.domain.game;

import SteamGame.recommend.domain.game.entity.Game;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class GamePriceTest {

    static final Instant NOW = Instant.parse("2026-12-18T00:00:00Z");

    static Game game(Integer usd, Integer usdOriginal, Integer krw, Integer krwOriginal, Instant endAt) {
        Game g = new Game();
        g.setPrice(usd);
        g.setOriginalPrice(usdOriginal);
        g.setPriceKrw(krw);
        g.setOriginalPriceKrw(krwOriginal);
        g.setDiscountEndAt(endAt == null ? null : OffsetDateTime.ofInstant(endAt, ZoneOffset.UTC));
        return g;
    }

    @Test
    void onSale_usesCurrencyColumns_andComputesPercent() {
        Game g = game(624, 2499, 675000, 2700000, NOW.plusSeconds(3600));

        GamePrice usd = GamePrice.of(g, GamePrice.Currency.USD, NOW);
        assertThat(usd.finalCents()).isEqualTo(624);
        assertThat(usd.originalCents()).isEqualTo(2499);
        assertThat(usd.discountPct()).isEqualTo(75);
        assertThat(usd.onSale()).isTrue();
        assertThat(usd.saleEndsAt()).isEqualTo(NOW.plusSeconds(3600));

        GamePrice krw = GamePrice.of(g, GamePrice.Currency.KRW, NOW);
        assertThat(krw.finalCents()).isEqualTo(675000);
        assertThat(krw.discountPct()).isEqualTo(75);
    }

    // 수집이 하루 한 번이라 끝난 할인이 남아 있을 수 있다, 종료 시각이 지났으면 원래 가격이 지금 가격이다
    @Test
    void expiredSale_fallsBackToOriginalPrice() {
        GamePrice p = GamePrice.of(game(624, 2499, null, null, NOW), GamePrice.Currency.USD, NOW);

        assertThat(p.finalCents()).isEqualTo(2499);
        assertThat(p.onSale()).isFalse();
        assertThat(p.discountPct()).isNull();
        assertThat(p.saleEndsAt()).isNull();
    }

    // 원화 할인은 원화 종료 시각으로 판정한다, 달러 할인이 남아 있어도 원화가 끝났으면 원래 가격이다
    @Test
    void krwSale_usesItsOwnEnd() {
        Game g = game(624, 2499, 675000, 2700000, NOW.plusSeconds(3600));
        g.setDiscountEndAtKrw(OffsetDateTime.ofInstant(NOW.minusSeconds(1), ZoneOffset.UTC));

        assertThat(GamePrice.of(g, GamePrice.Currency.USD, NOW).onSale()).isTrue();
        GamePrice krw = GamePrice.of(g, GamePrice.Currency.KRW, NOW);
        assertThat(krw.onSale()).isFalse();
        assertThat(krw.finalCents()).isEqualTo(2700000);
    }

    // 반올림해 0% 인 할인은 할인율을 내지 않는다, 카드에 '-0%' 가 보이지 않게 함
    @Test
    void tinyDiscount_hasNoPercent() {
        GamePrice p = GamePrice.of(game(996, 1000, null, null, null), GamePrice.Currency.USD, NOW);
        assertThat(p.discountPct()).isNull();
    }

    // 종료 시각을 모르는 할인은 다음 수집까지 할인 중으로 본다
    @Test
    void saleWithoutEnd_staysOnSale() {
        GamePrice p = GamePrice.of(game(500, 1000, null, null, null), GamePrice.Currency.USD, NOW);
        assertThat(p.onSale()).isTrue();
        assertThat(p.discountPct()).isEqualTo(50);
    }

    @Test
    void noPrice_isUnknown() {
        GamePrice p = GamePrice.of(game(1999, null, null, null, null), GamePrice.Currency.KRW, NOW);
        assertThat(p.finalCents()).isNull();
        assertThat(p.onSale()).isFalse();
    }

    // 퍼센트는 스팀처럼 반올림한다, 1999 에서 1599 는 20% 할인
    @Test
    void discountPct_isRounded() {
        GamePrice p = GamePrice.of(game(1599, 1999, null, null, null), GamePrice.Currency.USD, NOW);
        assertThat(p.discountPct()).isEqualTo(20);
    }
}
