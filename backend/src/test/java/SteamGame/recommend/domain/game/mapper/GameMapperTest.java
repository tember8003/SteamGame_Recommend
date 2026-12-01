package SteamGame.recommend.domain.game.mapper;

import SteamGame.recommend.domain.game.entity.Game;
import SteamGame.recommend.domain.recommendation.dto.SteamAppDTO;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GameMapperTest {

    private Game named(String name) {
        Game g = new Game();
        g.setAppid(1L);
        g.setName(name);
        return g;
    }

    @Test
    void convertToSteamDTO_preservesRealQuestionMark() {
        // 유물 ?→® 치환이 정상 물음표 제목을 손상시키던 회귀 방지
        SteamAppDTO dto = GameMapper.convertToSteamDTO(named("Who's Your Daddy?!"));
        assertThat(dto.getName()).isEqualTo("Who's Your Daddy?!");
        assertThat(dto.getName()).doesNotContain("®");
    }

    @Test
    void convertToSteamDTO_preservesTrademarkAndRegistered() {
        SteamAppDTO dto = GameMapper.convertToSteamDTO(named("Warhammer 40,000™ / Rocket League®"));
        assertThat(dto.getName()).isEqualTo("Warhammer 40,000™ / Rocket League®");
    }

    @Test
    void convertToSteamDTO_doesNotStripLatin1Letters() {
        // 과거 .replace("Â","") 가 정당한 Â 를 지우던 것 방지
        SteamAppDTO dto = GameMapper.convertToSteamDTO(named("Âbenteuer"));
        assertThat(dto.getName()).isEqualTo("Âbenteuer");
    }

    @Test
    void convertToSteamDTO_trimsSurroundingWhitespace() {
        SteamAppDTO dto = GameMapper.convertToSteamDTO(named("  Hollow Knight  "));
        assertThat(dto.getName()).isEqualTo("Hollow Knight");
    }

    @Test
    void convertToSteamDTO_nullName_returnsNull() {
        SteamAppDTO dto = GameMapper.convertToSteamDTO(named(null));
        assertThat(dto.getName()).isNull();
    }

    // 카드가 통화를 골라 보여 주도록 달러와 원화 가격을 함께 싣고, 통화마다 할인 종료 시각을 ISO 문자열로 준다
    @Test
    void convertToSteamDTO_carriesBothCurrenciesWithOwnSaleEndAndDeck() {
        java.time.Instant now = java.time.Instant.parse("2026-12-18T00:00:00Z");
        Game g = named("Hades");
        g.setPrice(624);
        g.setOriginalPrice(2499);
        g.setPriceKrw(675000);
        g.setOriginalPriceKrw(2700000);
        g.setDiscountEndAt(java.time.OffsetDateTime.parse("2027-01-04T18:00:00Z"));
        g.setDiscountEndAtKrw(java.time.OffsetDateTime.parse("2027-01-05T18:00:00Z"));
        g.setDeckCompat((short) 3);

        SteamAppDTO dto = GameMapper.convertToSteamDTO(g, now);

        assertThat(dto.isFree()).isFalse();
        assertThat(dto.getUsd()).isEqualTo(new SteamAppDTO.PriceView(624, 2499, 75, "2027-01-04T18:00:00Z"));
        assertThat(dto.getKrw()).isEqualTo(new SteamAppDTO.PriceView(675000, 2700000, 75, "2027-01-05T18:00:00Z"));
        assertThat(dto.getDeckCompat()).isEqualTo(3);
    }

    // 가격을 모르는 통화는 null 이라 화면이 가격을 숨기고, 무료 게임은 가격 없이 free 만 참이다
    @Test
    void convertToSteamDTO_unknownPriceIsNull_andFreeHasNoPrice() {
        Game paid = named("Paid");
        paid.setPrice(1999);
        SteamAppDTO dto = GameMapper.convertToSteamDTO(paid);
        assertThat(dto.getUsd()).isEqualTo(new SteamAppDTO.PriceView(1999, null, null, null));
        assertThat(dto.getKrw()).isNull();

        Game free = named("Free");
        free.setFree(true);
        SteamAppDTO f = GameMapper.convertToSteamDTO(free);
        assertThat(f.isFree()).isTrue();
        assertThat(f.getUsd()).isNull();
    }
}
