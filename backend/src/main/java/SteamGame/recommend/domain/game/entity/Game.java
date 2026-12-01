package SteamGame.recommend.domain.game.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;

@Entity
@Table(name = "games")
@NoArgsConstructor
@AllArgsConstructor
@Getter @Setter
public class Game {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long appid;

    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "image_url")
    private String imageUrl;

    @Column(name = "korean_support")
    private boolean koreanSupport;

    @Column(name = "is_free")
    private boolean isFree;

    @Column(name = "review_count")
    private Integer reviewCount;

    @Column(name = "release_date")
    private LocalDate releaseDate;

    @Column(name = "genres", length = 500)
    private String genres;

    @Column(name = "price")
    private Integer price;

    @Column(name = "developer")
    private String developer;

    @Column(name = "publisher")
    private String publisher;

    @Column(name = "last_crawled_at")
    private OffsetDateTime lastCrawledAt;

    // 할인 중일 때만 값이 있음, 할인이 끝났는지는 GamePrice 가 discountEndAt 으로 판정함
    @Column(name = "original_price")
    private Integer originalPrice;

    @Column(name = "discount_end_at")
    private OffsetDateTime discountEndAt;

    // 원화 가격, 단위는 price 와 같이 원의 1/100
    @Column(name = "price_krw")
    private Integer priceKrw;

    @Column(name = "original_price_krw")
    private Integer originalPriceKrw;

    @Column(name = "discount_end_at_krw")
    private OffsetDateTime discountEndAtKrw;

    // 스팀 호환 등급, 0 미확인, 1 미지원, 2 플레이 가능, 3 검증됨
    @Column(name = "deck_compat")
    private Short deckCompat;

    @Column(name = "machine_compat")
    private Short machineCompat;
}
