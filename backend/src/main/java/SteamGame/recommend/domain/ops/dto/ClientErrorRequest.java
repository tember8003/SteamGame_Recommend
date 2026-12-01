package SteamGame.recommend.domain.ops.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// 브라우저 오류 보고, 서버가 경로와 문구를 다시 다듬으므로 여기서는 크기만 막는다
public record ClientErrorRequest(
        @NotNull @Pattern(regexp = "JS|CSP") String kind,
        @Size(max = 256) String page,
        @NotBlank @Size(max = 1000) String message) {
}
