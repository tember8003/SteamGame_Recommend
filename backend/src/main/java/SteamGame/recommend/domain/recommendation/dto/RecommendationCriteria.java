package SteamGame.recommend.domain.recommendation.dto;

import SteamGame.recommend.domain.game.GamePrice;
import lombok.Builder;
import lombok.Getter;

import java.util.List;
import java.util.Set;

@Getter
@Builder(toBuilder = true)
public class RecommendationCriteria {
    private Integer players;
    private Integer budgetCents;
    // 예산을 견줄 가격 칸의 통화, 폼의 원화 예산은 KRW 이고 자연어에서 나온 예산은 파서가 달러로 주므로 USD 임
    @Builder.Default private GamePrice.Currency budgetCurrency = GamePrice.Currency.USD;
    // 화면 통화, 세일 판정과 설명의 가격이 이 통화를 따름
    @Builder.Default private GamePrice.Currency currency = GamePrice.Currency.USD;
    private boolean onSale;
    private boolean deckOk;
    private boolean hiddenGem;
    private String moodText;
    private List<String> includeTags;
    private List<String> excludeTags;
    private int review;
    private Boolean korean;
    private Boolean free;
    private Set<Long> excludeAppids;
    private boolean nlParseFailed;

    // 2인 이상이면 코옵 하드컷이 필요함
    public boolean needsCoop() { return players != null && players >= 2; }
    // 분위기 텍스트가 있으면 임베딩 경로를 탐
    public boolean hasMood() { return moodText != null && !moodText.isBlank(); }
    // 요청에서 추출한 포함 태그가 있으면 SQL 태그 필터를 건다
    public boolean hasIncludeTags() { return includeTags != null && !includeTags.isEmpty(); }
    // 하드 제약이 하나도 없으면 빈 요청으로 봄
    public boolean isEmpty() {
        return !hasMood() && budgetCents == null && !needsCoop()
                && !hasIncludeTags()
                && (excludeTags == null || excludeTags.isEmpty());
    }
}
