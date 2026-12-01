package SteamGame.recommend.domain.game.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.util.Set;

@Getter
@Setter
public class TextRequestDTO {
    // 그대로 Gemini 태그 추출과 임베딩으로 가므로 길이를 막아 한 번에 토큰을 크게 쓰지 못하게 함
    @NotBlank
    @Size(max = 500)
    private String text;
    private int review;
    private Boolean korean_check;
    private Boolean free_check;
    // 다시추천으로 쌓이는 제외 목록, 프론트가 최근 500개만 보냄
    @Size(max = 500)
    private Set<Long> excludeAppids;

    @Size(max = 64)
    private String clientId;
}
