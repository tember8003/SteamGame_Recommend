package SteamGame.recommend.domain.game.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

// 형식이 틀린 ID 가 서비스까지 가면 steamApi 서킷이 실패로 세어 모든 사용자의 프로필 추천이 막힌다
class SteamIdRequestDTOValidationTest {
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private Set<ConstraintViolation<SteamIdRequestDTO>> validate(String steamId) {
        SteamIdRequestDTO dto = new SteamIdRequestDTO();
        dto.setSteamId(steamId);
        return validator.validate(dto);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://steamcommunity.com/id/myvanity",
            "7656119800000123",
            "765611980000012345",
            "7656119800000123a",
            " 76561198000001234",
            "00000000000000000"
    })
    void rejectsAnythingButSeventeenDigits(String steamId) {
        assertThat(validate(steamId))
                .extracting(v -> v.getPropertyPath().toString())
                .contains("steamId");
    }

    @Test
    void acceptsSeventeenDigits() {
        assertThat(validate("76561198000001234")).isEmpty();
    }
}
