package SteamGame.recommend.domain.recommendation.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@NoArgsConstructor
@Getter
@Setter
public class RecommendationResultDTO {
    private List<String> usedTags;
    private List<SteamAppDTO> recommendedGame;
    private List<ReviewResponseDTO> review;
    // 비슷한 게임 추천 아래에 붙는 덜 알려진 인디 칸, 다른 추천 응답에서는 빈 배열
    private List<IndiePickDTO> indieGames = List.of();

    public RecommendationResultDTO(List<String> usedTags,
                                   List<SteamAppDTO> recommendedGame,
                                   List<ReviewResponseDTO> review) {
        this(usedTags, recommendedGame, review, List.of());
    }

    public RecommendationResultDTO(List<String> usedTags,
                                   List<SteamAppDTO> recommendedGame,
                                   List<ReviewResponseDTO> review,
                                   List<IndiePickDTO> indieGames) {
        this.usedTags = usedTags;
        this.recommendedGame = recommendedGame;
        this.review = review;
        this.indieGames = indieGames == null ? List.of() : indieGames;
    }
}
