package SteamGame.recommend.domain.recommendation.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.Set;

// 예전 세션 길이 필드는 더 받지 않는다, 이전 프론트가 보내도 JacksonConfig 가 모르는 필드를 무시해 200 으로 처리됨
@Getter
@Setter
public class MatchRequestDTO {
    @Size(max = 500) private String rawText;              // Gemini 파서로 가는 자유 서술, 길이를 막아 토큰 낭비를 막음
    @Min(1) private Integer players;              // null 이면 인원 제약이 없고 값이 있으면 1 이상이어야 한다
    @PositiveOrZero @Max(100_000) private Integer budgetUsd;          // 예산 상한을 달러로 받는다, 센트로 바꿀 때 넘치지 않게 상한을 둠(자연어 예산은 ConstraintResolver 가 따로 막음)
    @PositiveOrZero @Max(10_000_000) private Integer budgetKrw;       // currency 가 KRW 일 때 쓰는 원화 예산
    @Pattern(regexp = "USD|KRW") private String currency;             // 화면 통화, 없으면 USD
    private Boolean onSale;                       // 지금 할인 중인 게임만
    private Boolean deckOk;                       // 스팀 덱에서 플레이 가능 이상만
    private Boolean hiddenGem;                    // 리뷰가 적고 평가가 높은 게임만
    @Size(max = 20) private List<String> moodTags;
    @Size(max = 20) private List<String> excludeTags;
    @Min(0) private int review;                   // 기존 플로우와 리뷰수 의미가 같다
    private Boolean korean;
    private Boolean free;
    @Size(max = 500) private Set<Long> excludeAppids;     // 프론트가 최근 500개만 보냄
    @Size(max = 64) private String clientId;      // 익명 기기 로컬 키, 없으면 취향 부스트를 적용하지 않는다
}
