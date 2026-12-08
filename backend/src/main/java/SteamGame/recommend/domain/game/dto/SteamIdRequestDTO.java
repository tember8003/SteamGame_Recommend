package SteamGame.recommend.domain.game.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.util.Set;

@Setter
@Getter
public class SteamIdRequestDTO {
    // 형식이 틀린 ID 가 SteamApiService 까지 가면 steamApi 서킷이 실패로 세어 다른 사용자 요청까지 막히므로 여기서 400 으로 끊음
    @NotBlank
    @Pattern(regexp = "\\d{17}")
    private String steamId;
    private int review;
    private Boolean korean_check;
    private Boolean free_check;
    // 다시추천으로 쌓이는 제외 목록, 프론트가 최근 500개만 보냄
    @Size(max = 500)
    private Set<Long> excludeAppids;

    @Size(max = 64)
    private String clientId;

}
