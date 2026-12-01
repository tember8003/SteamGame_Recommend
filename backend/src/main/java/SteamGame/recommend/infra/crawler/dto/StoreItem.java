package SteamGame.recommend.infra.crawler.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

// originalPrice 는 할인 중일 때만 값이 있고 discountEndAt 은 그 할인이 끝나는 시각임
// deckCompat, machineCompat 은 스팀 호환 등급(0 미확인, 1 미지원, 2 플레이 가능, 3 검증됨)이고 응답에 없으면 null
public record StoreItem(
        long appid, String name, String description, String imageUrl,
        boolean isFree, Boolean koreanSupport, String genres, Integer price,
        LocalDate releaseDate, String developer, String publisher,
        int reviewCount, BigDecimal positivePercentage, String reviewScore,
        List<AppTag> tags,
        Integer originalPrice, Instant discountEndAt, Integer deckCompat, Integer machineCompat) {

    // koreanSupport 가 null 이면 응답에 언어 목록이 없었다는 뜻이라 저장소가 기존 값을 지킴
    public StoreItem {
        tags = tags == null ? List.of() : List.copyOf(tags);
    }

    // 할인과 기기 정보가 없는 항목, 할인과 호환 칸이 생기기 전의 호출부와 테스트가 그대로 쓰게 둠
    public StoreItem(long appid, String name, String description, String imageUrl,
                     boolean isFree, Boolean koreanSupport, String genres, Integer price,
                     LocalDate releaseDate, String developer, String publisher,
                     int reviewCount, BigDecimal positivePercentage, String reviewScore,
                     List<AppTag> tags) {
        this(appid, name, description, imageUrl, isFree, koreanSupport, genres, price, releaseDate,
                developer, publisher, reviewCount, positivePercentage, reviewScore, tags,
                null, null, null, null);
    }
}
