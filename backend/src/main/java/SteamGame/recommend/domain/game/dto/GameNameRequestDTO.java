package SteamGame.recommend.domain.game.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.util.Set;

@Getter
@Setter
public class GameNameRequestDTO {
    @NotBlank
    @Size(max = 200)
    private String GameName;
    private int review;
    private Boolean korean_check;
    private Boolean free_check;
    // 다시추천으로 쌓이는 제외 목록, 프론트가 최근 500개만 보냄
    @Size(max = 500)
    private Set<Long> excludeAppids;

    @Size(max = 64)
    private String clientId;
}
