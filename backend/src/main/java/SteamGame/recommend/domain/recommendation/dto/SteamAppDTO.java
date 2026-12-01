package SteamGame.recommend.domain.recommendation.dto;

import SteamGame.recommend.domain.impression.entity.ImpressionSource;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class SteamAppDTO {
    private Long appid;
    private String name;
    private String shortDescription;
    private String headerImage;
    private String steamStore;

    // 가격은 달러와 원화를 함께 실어 화면 언어가 통화를 고름, 모르는 통화는 null
    private boolean free;
    private PriceView usd;
    private PriceView krw;
    // 스팀 덱 호환 등급, 0 미확인, 1 미지원, 2 플레이 가능, 3 검증됨
    private Integer deckCompat;

    // 금액은 통화의 1/100 단위, originalCents 와 discountPct 는 할인 중일 때만 값이 있음
    // saleEndsAt 은 그 통화 할인이 끝나는 시각(ISO-8601)이고 모르면 null
    public record PriceView(Integer finalCents, Integer originalCents, Integer discountPct, String saleEndsAt) {
    }

    // 비슷한 게임 추천에서 그 게임을 고른 순위기, 노출 기록에만 쓰고 응답에는 싣지 않는다
    @JsonIgnore
    private ImpressionSource source;
}
