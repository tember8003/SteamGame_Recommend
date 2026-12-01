package SteamGame.recommend.domain.game.mapper;

import SteamGame.recommend.domain.game.GamePrice;
import SteamGame.recommend.domain.recommendation.dto.SteamAppDTO;
import SteamGame.recommend.domain.game.entity.Game;
import SteamGame.recommend.domain.recommendation.dto.ReviewResponseDTO;
import SteamGame.recommend.domain.game.entity.Review;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class GameMapper {
    private final static String STEAM_STORE_URL = "https://store.steampowered.com/app/";

    public static SteamAppDTO convertToSteamDTO(Game game) {
        return convertToSteamDTO(game, Instant.now());
    }

    // now 를 받아 끝난 할인 판정을 테스트에서 고정할 수 있게 함
    public static SteamAppDTO convertToSteamDTO(Game game, Instant now) {
        SteamAppDTO app = new SteamAppDTO();
        app.setName(cleanGameName(game.getName()));
        app.setAppid(game.getAppid());
        app.setShortDescription(game.getDescription());
        app.setHeaderImage(game.getImageUrl());
        app.setSteamStore(STEAM_STORE_URL + game.getAppid() + "?l=korean");
        app.setFree(game.isFree());
        if (!game.isFree()) {
            GamePrice usd = GamePrice.of(game, GamePrice.Currency.USD, now);
            GamePrice krw = GamePrice.of(game, GamePrice.Currency.KRW, now);
            app.setUsd(view(usd));
            app.setKrw(view(krw));
        }
        app.setDeckCompat(game.getDeckCompat() == null ? null : game.getDeckCompat().intValue());
        return app;
    }

    private static SteamAppDTO.PriceView view(GamePrice p) {
        if (p.finalCents() == null) return null;
        return new SteamAppDTO.PriceView(p.finalCents(), p.originalCents(), p.discountPct(),
                p.saleEndsAt() == null ? null : p.saleEndsAt().toString());
    }

    public static ReviewResponseDTO convertToReviewDTO(Review review){
        ReviewResponseDTO dto = new ReviewResponseDTO();
        dto.setPositiveReview(review.getPositiveReviewText());
        dto.setNegativeReview(review.getNegativeReviewText());
        dto.setReviewSummary(review.getReviewScore());
        dto.setPositiveRating(review.getPositivePercentage());
        return dto;
    }

    // 이름은 정상 UTF-8 로 저장돼 인코딩 정리가 필요 없다, 앞뒤 공백만 다듬는다
    // 과거 치환(?→®, Â®→®, Â→"" 등)은 정상 문자를 파괴하던 H2 시절 유물이라 제거함, 다시 넣지 않는다
    private static String cleanGameName(String name) {
        if (name == null) return null;
        return name.trim();
    }
}
