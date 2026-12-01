package SteamGame.recommend.domain.game.dto;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.Set;

@Getter
@Setter
public class GameRequestDTO {
    @Size(max = 20)
    private String[] tags;
    private int review;
    private Boolean korean_check;
    private Boolean free_check;
    @Size(max = 20)
    private String[] excludedTag;
    // 다시추천으로 쌓이는 제외 목록, 프론트가 최근 500개만 보냄
    @Size(max = 500)
    private Set<Long> excludeAppids;

    @Size(max = 64)
    private String clientId;
}
