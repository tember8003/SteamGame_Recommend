package SteamGame.recommend.domain.recommendation.service;

import SteamGame.recommend.domain.game.GamePrice;
import SteamGame.recommend.domain.game.entity.Game;
import SteamGame.recommend.domain.game.entity.Review;
import SteamGame.recommend.domain.recommendation.MatchConstants;
import SteamGame.recommend.domain.recommendation.dto.ExplanationItem;
import SteamGame.recommend.domain.recommendation.dto.MatchExplanation;
import SteamGame.recommend.domain.recommendation.dto.RecommendationCriteria;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// 후보 게임마다 사유와 주의점을 결정적 규칙으로 조립함, 문장을 굽지 않고 코드와 파라미터만 냄
// 상태가 없으나 다른 서비스와 주입 방식을 맞추려고 인스턴스 메서드로 둠
@Service
public class ExplanationBuilder {

    // 끝난 할인 판정에 쓰는 시각, 테스트는 고정 시계를 넣음
    private final Clock clock;

    public ExplanationBuilder() {
        this(Clock.systemUTC());
    }

    ExplanationBuilder(Clock clock) {
        this.clock = clock;
    }

    // 기존 8인자 호출 호환을 유지한다, 태그 완화 여부는 false 로 위임함
    public MatchExplanation build(Game game, Review review, List<String> gameTags, RecommendationCriteria c,
                                   boolean moodPath, int rank, boolean reviewRelaxed, String likedGameName) {
        return build(game, review, gameTags, c, moodPath, rank, reviewRelaxed, false, likedGameName);
    }

    public MatchExplanation build(Game game, Review review, List<String> gameTags, RecommendationCriteria c,
                                   boolean moodPath, int rank, boolean reviewRelaxed, boolean tagsRelaxed,
                                   String likedGameName) {
        List<String> tags = gameTags == null ? List.of() : gameTags;
        boolean isFree = game != null && game.isFree();
        Integer reviewCount = game == null ? null : game.getReviewCount();
        BigDecimal positivePct = review == null ? null : review.getPositivePercentage();
        Integer budgetCents = c.getBudgetCents();
        Integer players = c.getPlayers();
        Instant now = clock.instant();
        // 예산은 예산 통화 칸으로, 할인 표시는 화면 통화 칸으로 판정함, 둘이 다를 수 있음(자연어 예산은 달러)
        GamePrice budgetPrice = (game == null || isFree) ? null : GamePrice.of(game, c.getBudgetCurrency(), now);
        GamePrice shownPrice = (game == null || isFree) ? null : GamePrice.of(game, c.getCurrency(), now);

        List<ExplanationItem> reasons = new ArrayList<>();
        addBecauseYouLikedReason(reasons, likedGameName);
        addTagMatchReason(reasons, c.getIncludeTags(), tags);
        addPriceReason(reasons, isFree, budgetPrice, budgetCents, c.getBudgetCurrency());
        addOnSaleReason(reasons, shownPrice);
        addCoopReason(reasons, c.needsCoop(), tags);
        addSoloReason(reasons, players, tags);
        reasons.add(wellReviewedReason(positivePct, reviewCount));
        addHiddenGemReason(reasons, reviewCount, positivePct);
        addMoodMatchReason(reasons, moodPath, rank);

        List<ExplanationItem> caveats = new ArrayList<>();
        addIf(caveats, c.needsCoop(), "PLAYER_COUNT_APPROX");
        addSalePriceBudgetCaveat(caveats, budgetPrice, budgetCents);
        addIf(caveats, c.hasMood() && !moodPath, "MOOD_UNAVAILABLE");
        addIf(caveats, reviewRelaxed, "REVIEW_RELAXED");
        addIf(caveats, tagsRelaxed, "TAGS_RELAXED");

        return new MatchExplanation(reasons, caveats);
    }

    // 요청에서 추출한 포함 태그 중 실제 게임이 가진 태그를 요청 순서대로 사유에 실음
    private void addTagMatchReason(List<ExplanationItem> reasons, List<String> includeTags, List<String> gameTags) {
        if (includeTags == null || includeTags.isEmpty() || gameTags.isEmpty()) {
            return;
        }
        List<String> matched = includeTags.stream().filter(gameTags::contains).distinct().toList();
        if (!matched.isEmpty()) {
            reasons.add(new ExplanationItem("TAG_MATCH", Map.of("tags", matched)));
        }
    }

    // 화면 통화로 지금 할인 중이면 할인율을 냄
    private void addOnSaleReason(List<ExplanationItem> reasons, GamePrice shown) {
        if (shown != null && shown.onSale() && shown.discountPct() != null) {
            reasons.add(new ExplanationItem("ON_SALE", Map.of("discountPct", shown.discountPct())));
        }
    }

    // 리뷰가 적고 평가가 높은 게임은 숨은 명작으로 알려 줌, 기준은 매칭 필터와 같음
    private void addHiddenGemReason(List<ExplanationItem> reasons, Integer reviewCount, BigDecimal positivePct) {
        if (reviewCount != null && positivePct != null
                && reviewCount <= MatchConstants.HIDDEN_GEM_MAX_REVIEWS
                && positivePct.compareTo(BigDecimal.valueOf(MatchConstants.HIDDEN_GEM_MIN_POSITIVE)) >= 0) {
            reasons.add(new ExplanationItem("HIDDEN_GEM", Map.of()));
        }
    }

    // 세일가로만 예산 안에 들면 세일이 끝나면 예산을 넘는다고 알려 줌, 종료 시각을 알면 함께 실음
    private void addSalePriceBudgetCaveat(List<ExplanationItem> caveats, GamePrice price, Integer budgetCents) {
        if (price == null || budgetCents == null || !price.onSale()) {
            return;
        }
        if (price.finalCents() <= budgetCents && price.originalCents() > budgetCents) {
            Map<String, Object> params = price.saleEndsAt() == null
                    ? Map.of()
                    : Map.of("endsAt", price.saleEndsAt().toString());
            caveats.add(new ExplanationItem("SALE_PRICE_BUDGET", params));
        }
    }

    // 취향에 가장 가까운 좋아요 게임이 정해졌을 때만 맨 앞에 지명 사유를 냄, 임계 판정과 이름 조회는 오케스트레이션 책임임
    private void addBecauseYouLikedReason(List<ExplanationItem> reasons, String likedGameName) {
        if (likedGameName != null && !likedGameName.isBlank()) {
            reasons.add(new ExplanationItem("BECAUSE_YOU_LIKED", Map.of("gameName", likedGameName)));
        }
    }

    // 무료면 IS_FREE 만, 아니면 예산 이내일 때만 WITHIN_BUDGET 을 냄, 화면이 금액을 그 통화로 쓰도록 통화를 함께 실음
    private void addPriceReason(List<ExplanationItem> reasons, boolean isFree, GamePrice price, Integer budgetCents,
                                GamePrice.Currency currency) {
        if (isFree) {
            reasons.add(new ExplanationItem("IS_FREE", Map.of()));
            return;
        }
        if (budgetCents != null && price != null && price.finalCents() != null && price.finalCents() <= budgetCents) {
            reasons.add(new ExplanationItem("WITHIN_BUDGET", Map.of(
                    "priceCents", price.finalCents(), "budgetCents", budgetCents, "currency", currency.name())));
        }
    }

    // 코옵이 필요할 때 게임 태그에 실제로 있는 코옵 계열 태그 중 첫 매칭만 param 으로 냄
    private void addCoopReason(List<ExplanationItem> reasons, boolean needsCoop, List<String> gameTags) {
        if (!needsCoop) {
            return;
        }
        gameTags.stream().filter(MatchConstants.COOP_TAGS::contains).findFirst()
                .ifPresent(tag -> reasons.add(new ExplanationItem("COOP_SUPPORTED", Map.of("tag", tag))));
    }

    // 혼자 플레이를 요청했고 싱글플레이 태그가 있을 때만 냄
    private void addSoloReason(List<ExplanationItem> reasons, Integer players, List<String> gameTags) {
        if (players != null && players == 1 && gameTags.contains("Singleplayer")) {
            reasons.add(new ExplanationItem("SOLO_FRIENDLY", Map.of()));
        }
    }

    // 품질 근거라 항상 냄, 값이 없는 항목만 params 에서 빠짐
    private ExplanationItem wellReviewedReason(BigDecimal positivePct, Integer reviewCount) {
        Map<String, Object> params = new LinkedHashMap<>();
        if (positivePct != null) {
            params.put("positivePct", positivePct);
        }
        if (reviewCount != null) {
            params.put("reviewCount", reviewCount);
        }
        return new ExplanationItem("WELL_REVIEWED", params);
    }

    // 임베딩 분위기 경로로 뽑힌 게임에만 냄, 순위 산정과 최종 개수 자르기는 오케스트레이션 책임임
    private void addMoodMatchReason(List<ExplanationItem> reasons, boolean moodPath, int rank) {
        if (moodPath) {
            reasons.add(new ExplanationItem("MOOD_MATCH", Map.of("rank", rank)));
        }
    }

    // 파라미터 없는 주의점 공통 추가, 조건이 참일 때만 리스트에 넣음
    private void addIf(List<ExplanationItem> items, boolean condition, String code) {
        if (condition) {
            items.add(new ExplanationItem(code, Map.of()));
        }
    }
}
