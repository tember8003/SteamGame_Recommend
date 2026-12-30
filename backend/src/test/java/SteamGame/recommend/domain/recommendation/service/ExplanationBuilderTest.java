package SteamGame.recommend.domain.recommendation.service;

import SteamGame.recommend.domain.game.GamePrice;
import SteamGame.recommend.domain.game.entity.Game;
import SteamGame.recommend.domain.game.entity.Review;
import SteamGame.recommend.domain.recommendation.dto.ExplanationItem;
import SteamGame.recommend.domain.recommendation.dto.MatchExplanation;
import SteamGame.recommend.domain.recommendation.dto.RecommendationCriteria;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ExplanationBuilderTest {

    static final Instant NOW = Instant.parse("2026-12-18T00:00:00Z");
    ExplanationBuilder builder = new ExplanationBuilder(Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void freeCoopGameProducesExpectedCodes() {
        Game g = game(true, 0, 152000);
        Review r = review(96);
        RecommendationCriteria c = criteria(4, 2000, "협동");

        MatchExplanation e = builder.build(g, r, List.of("Online Co-Op"), c, true, 1, false, null);

        assertThat(codes(e.reasons())).contains("IS_FREE", "COOP_SUPPORTED", "WELL_REVIEWED", "MOOD_MATCH");
        assertThat(codes(e.caveats())).contains("PLAYER_COUNT_APPROX");
        assertThat(codes(e.caveats())).doesNotContain("SALE_PRICE_BUDGET");
        assertThat(itemOf(e.reasons(), "COOP_SUPPORTED").params()).isEqualTo(Map.of("tag", "Online Co-Op"));
        assertThat(itemOf(e.reasons(), "MOOD_MATCH").params()).isEqualTo(Map.of("rank", 1));
    }

    @Test
    void moodRequestedWithoutMoodPathAddsMoodUnavailable() {
        Game g = game(false, 999, 10);
        Review r = review(90);
        RecommendationCriteria c = criteria(1, null, "cozy");

        MatchExplanation e = builder.build(g, r, List.of(), c, false, 1, false, null);

        assertThat(codes(e.caveats())).contains("MOOD_UNAVAILABLE");
        assertThat(codes(e.reasons())).doesNotContain("MOOD_MATCH");
    }

    @Test
    void soloFriendlyReasonForSingleplayerTag() {
        Game g = game(false, 500, 300);
        Review r = review(85);
        RecommendationCriteria c = criteria(1, null, null);

        MatchExplanation e = builder.build(g, r, List.of("Singleplayer"), c, false, 1, false, null);

        assertThat(codes(e.reasons())).contains("SOLO_FRIENDLY");
        assertThat(codes(e.caveats())).doesNotContain("PLAYER_COUNT_APPROX");
    }

    // 정가로 예산 안이면 주의점이 붙지 않는다, 예전의 '할인 없는 정가 표시' 주의는 사실과 달라 없앴다
    @Test
    void withinBudgetReason_atFullPrice_hasNoSaleCaveat() {
        Game g = game(false, 1500, 50);
        Review r = review(70);
        RecommendationCriteria c = criteria(1, 2000, null);

        MatchExplanation e = builder.build(g, r, List.of(), c, false, 1, false, null);

        assertThat(codes(e.reasons())).contains("WITHIN_BUDGET").doesNotContain("ON_SALE");
        assertThat(codes(e.caveats())).doesNotContain("SALE_PRICE_BUDGET");
        assertThat(itemOf(e.reasons(), "WITHIN_BUDGET").params())
                .isEqualTo(Map.of("priceCents", 1500, "budgetCents", 2000, "currency", "USD"));
    }

    // 세일가로만 예산 안이면 세일이 끝나는 시각과 함께 주의점을 붙인다
    @Test
    void onSale_addsReason_andCaveatWhenOnlySalePriceFitsBudget() {
        Game g = game(false, 624, 50);
        g.setOriginalPrice(2499);
        g.setDiscountEndAt(OffsetDateTime.parse("2027-01-04T18:00:00Z"));
        RecommendationCriteria c = criteria(1, 1000, null);

        MatchExplanation e = builder.build(g, review(90), List.of(), c, false, 1, false, null);

        assertThat(itemOf(e.reasons(), "ON_SALE").params()).isEqualTo(Map.of("discountPct", 75));
        assertThat(itemOf(e.caveats(), "SALE_PRICE_BUDGET").params())
                .isEqualTo(Map.of("endsAt", "2027-01-04T18:00:00Z"));
    }

    // 종료 시각이 지난 할인은 원래 가격으로 보므로 할인 사유도, 예산 사유도 붙지 않는다
    @Test
    void expiredSale_isNotOnSale_andFullPriceIsCompared() {
        Game g = game(false, 624, 50);
        g.setOriginalPrice(2499);
        g.setDiscountEndAt(OffsetDateTime.ofInstant(NOW.minusSeconds(1), ZoneOffset.UTC));

        MatchExplanation e = builder.build(g, review(90), List.of(), criteria(1, 1000, null), false, 1, false, null);

        assertThat(codes(e.reasons())).doesNotContain("ON_SALE").doesNotContain("WITHIN_BUDGET");
    }

    // 원화 화면에서 원화 예산이면 원화 가격과 견주고 통화를 함께 싣는다
    @Test
    void krwBudget_usesKrwPrice() {
        Game g = game(false, 1999, 50);
        g.setPriceKrw(1600000);
        RecommendationCriteria c = RecommendationCriteria.builder().players(1).budgetCents(2000000)
                .budgetCurrency(GamePrice.Currency.KRW).currency(GamePrice.Currency.KRW).build();

        MatchExplanation e = builder.build(g, review(90), List.of(), c, false, 1, false, null);

        assertThat(itemOf(e.reasons(), "WITHIN_BUDGET").params())
                .isEqualTo(Map.of("priceCents", 1600000, "budgetCents", 2000000, "currency", "KRW"));
    }

    // 리뷰가 적고 평가가 높으면 숨은 명작 사유를 붙인다
    @Test
    void hiddenGemReason_forFewReviewsAndHighPositive() {
        RecommendationCriteria c = criteria(1, null, null);

        assertThat(codes(builder.build(game(false, 999, 800), review(95), List.of(), c, false, 1, false, null).reasons()))
                .contains("HIDDEN_GEM");
        assertThat(codes(builder.build(game(false, 999, 5000), review(95), List.of(), c, false, 1, false, null).reasons()))
                .doesNotContain("HIDDEN_GEM");
        assertThat(codes(builder.build(game(false, 999, 800), review(85), List.of(), c, false, 1, false, null).reasons()))
                .doesNotContain("HIDDEN_GEM");
    }

    @Test
    void reviewRelaxedFlagAddsCaveat() {
        Game g = game(false, 500, 50);
        Review r = review(70);
        RecommendationCriteria c = criteria(1, null, null);

        MatchExplanation e = builder.build(g, r, List.of(), c, false, 1, true, null);

        assertThat(codes(e.caveats())).contains("REVIEW_RELAXED");
    }

    @Test
    void coopSupportedPicksFirstMatchingTagInGameOrder() {
        Game g = game(false, 999, 10);
        Review r = review(80);
        RecommendationCriteria c = criteria(2, null, null);

        MatchExplanation e = builder.build(g, r, List.of("Multiplayer", "Co-op"), c, false, 1, false, null);

        assertThat(itemOf(e.reasons(), "COOP_SUPPORTED").params()).isEqualTo(Map.of("tag", "Multiplayer"));
    }

    @Test
    void wellReviewedAlwaysAddedButOmitsNullParams() {
        Game g = game(false, 999, null);
        Review r = review(null);
        RecommendationCriteria c = criteria(1, null, null);

        MatchExplanation e = builder.build(g, r, List.of(), c, false, 1, false, null);

        assertThat(codes(e.reasons())).contains("WELL_REVIEWED");
        assertThat(itemOf(e.reasons(), "WELL_REVIEWED").params()).isEmpty();
    }

    @Test
    void likedGameNameAddsBecauseYouLikedReasonFirst() {
        Game g = game(false, 500, 300);
        Review r = review(85);
        RecommendationCriteria c = criteria(1, null, null);

        MatchExplanation e = builder.build(g, r, List.of(), c, false, 1, false, "Hollow Knight");

        assertThat(e.reasons().get(0).code()).isEqualTo("BECAUSE_YOU_LIKED");
        assertThat(e.reasons().get(0).params()).isEqualTo(Map.of("gameName", "Hollow Knight"));
    }

    @Test
    void includeTagMatchAddsTagMatchReason() {
        Game g = game(false, 500, 300);
        Review r = review(85);
        RecommendationCriteria c = RecommendationCriteria.builder()
                .includeTags(List.of("2.5D", "Puzzle"))
                .build();

        MatchExplanation e = builder.build(g, r, List.of("Indie", "2.5D", "Casual"), c, false, 1, false, null);

        assertThat(codes(e.reasons())).contains("TAG_MATCH");
        assertThat(itemOf(e.reasons(), "TAG_MATCH").params()).isEqualTo(Map.of("tags", List.of("2.5D")));
    }

    @Test
    void tagsRelaxedFlagAddsCaveat() {
        Game g = game(false, 500, 300);
        Review r = review(85);
        RecommendationCriteria c = RecommendationCriteria.builder()
                .includeTags(List.of("2.5D"))
                .build();

        MatchExplanation e = builder.build(g, r, List.of("Action"), c, false, 1, false, true, null);

        assertThat(codes(e.caveats())).contains("TAGS_RELAXED");
        assertThat(codes(e.reasons())).doesNotContain("TAG_MATCH");
    }

    @Test
    void blankOrNullLikedGameNameOmitsBecauseYouLikedReason() {
        Game g = game(false, 500, 300);
        Review r = review(85);
        RecommendationCriteria c = criteria(1, null, null);

        assertThat(codes(builder.build(g, r, List.of(), c, false, 1, false, null).reasons()))
                .doesNotContain("BECAUSE_YOU_LIKED");
        assertThat(codes(builder.build(g, r, List.of(), c, false, 1, false, "  ").reasons()))
                .doesNotContain("BECAUSE_YOU_LIKED");
    }

    private Game game(boolean free, Integer price, Integer reviewCount) {
        Game g = new Game();
        g.setFree(free);
        g.setPrice(price);
        g.setReviewCount(reviewCount);
        return g;
    }

    private Review review(Integer positivePct) {
        Review r = new Review();
        if (positivePct != null) {
            r.setPositivePercentage(BigDecimal.valueOf(positivePct));
        }
        return r;
    }

    private RecommendationCriteria criteria(Integer players, Integer budgetCents, String moodText) {
        return RecommendationCriteria.builder()
                .players(players)
                .budgetCents(budgetCents)
                .moodText(moodText)
                .build();
    }

    private List<String> codes(List<ExplanationItem> items) {
        return items.stream().map(ExplanationItem::code).toList();
    }

    private ExplanationItem itemOf(List<ExplanationItem> items, String code) {
        return items.stream().filter(i -> i.code().equals(code)).findFirst()
                .orElseThrow(() -> new AssertionError("코드가 없음: " + code));
    }
}
