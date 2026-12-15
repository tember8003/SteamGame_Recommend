package SteamGame.recommend.infra.crawler;

import SteamGame.recommend.infra.crawler.dto.AppTag;
import SteamGame.recommend.infra.crawler.dto.PriceOffer;
import SteamGame.recommend.infra.crawler.dto.StoreItem;
import SteamGame.recommend.support.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(CatalogUpsertRepository.class)
public class CatalogUpsertRepositoryTest extends PostgresTestBase {

    @Autowired CatalogUpsertRepository repo;
    @Autowired JdbcTemplate jdbc;

    static StoreItem item(String description, List<AppTag> tags, int reviews) {
        return new StoreItem(570L, "Dota 2", description, "https://img/570", true, true, "Strategy",
                null, LocalDate.of(2013, 7, 9), "Valve", "Valve",
                reviews, new BigDecimal("82.00"), "Very Positive", tags);
    }

    Integer votes(String tag) {
        return jdbc.queryForObject("""
                SELECT gt.votes FROM game_tags gt JOIN tags t ON t.id = gt.tag_id
                JOIN games g ON g.id = gt.game_id WHERE g.appid = 570 AND t.name = ?""", Integer.class, tag);
    }

    java.sql.Timestamp contentUpdatedAt() {
        return jdbc.queryForObject("SELECT content_updated_at FROM games WHERE appid=570", java.sql.Timestamp.class);
    }

    static StoreItem item(String name, String description, String genres, List<AppTag> tags, int reviews) {
        return new StoreItem(570L, name, description, "https://img/570", true, true, genres,
                null, LocalDate.of(2013, 7, 9), "Valve", "Valve",
                reviews, new BigDecimal("82.00"), "Very Positive", tags);
    }

    // 임베딩 재계산의 기준이라, 매일 같은 값이 다시 들어오는 것만으로는 바뀌지 않아야 한다
    // 태그, 리뷰 수, 이미지처럼 임베딩 글의 뜻을 바꾸지 않는 칸도 기준에서 뺀다
    @Test
    void upsertItem_sameContentOrNonContentChange_keepsContentUpdatedAt() {
        repo.upsertItem(item("Dota 2", "desc", "Strategy", List.of(new AppTag("MOBA", 900)), 100));
        assertThat(contentUpdatedAt()).isNull();

        repo.upsertItem(item("Dota 2", "desc", "Strategy", List.of(new AppTag("MOBA", 950), new AppTag("Free to Play", 10)), 200));
        assertThat(contentUpdatedAt()).isNull();

        // 응답에서 설명이나 장르가 빠지면 기존 값을 지키므로 내용 변경이 아니다
        repo.upsertItem(item("Dota 2", null, null, List.of(new AppTag("MOBA", 950)), 200));
        assertThat(contentUpdatedAt()).isNull();
    }

    @Test
    void upsertItem_nameOrDescriptionChange_stampsContentUpdatedAt() {
        repo.upsertItem(item("Dota 2", "desc", "Strategy", List.of(), 100));

        repo.upsertItem(item("Dota 2", "new desc", "Strategy", List.of(), 100));
        assertThat(contentUpdatedAt()).isNotNull();

        jdbc.update("UPDATE games SET content_updated_at = NULL WHERE appid = 570");
        repo.upsertItem(item("Dota 2: Reborn", "new desc", "Strategy", List.of(), 100));
        assertThat(contentUpdatedAt()).isNotNull();
    }

    // 장르는 상위 20개 태그에서 가중치 순으로 뽑은 값이라 순서와 구성이 자주 흔들림, 태그와 같은 이유로 기준에서 뺀다
    @Test
    void upsertItem_genresOnlyChange_doesNotStamp() {
        repo.upsertItem(item("Dota 2", "desc", "Action, Strategy", List.of(), 100));

        repo.upsertItem(item("Dota 2", "desc", "Strategy, Action", List.of(), 100));
        repo.upsertItem(item("Dota 2", "desc", "Strategy, Action, Free To Play", List.of(), 100));

        assertThat(contentUpdatedAt()).isNull();
    }

    // 이미 찍힌 시각은 다음 실행에서 같은 내용이 다시 들어와도 지켜야 한다, 지우면 아직 다시 임베딩하지 않은 변경이 사라진다
    @Test
    void upsertItem_keepsExistingContentUpdatedAt_whenContentUnchanged() {
        repo.upsertItem(item("Dota 2", "desc", "Strategy", List.of(), 100));
        repo.upsertItem(item("Dota 2", "new desc", "Strategy", List.of(), 100));
        java.sql.Timestamp stamped = contentUpdatedAt();
        assertThat(stamped).isNotNull();

        repo.upsertItem(item("Dota 2", "new desc", "Action", List.of(new AppTag("MOBA", 1)), 999));

        assertThat(contentUpdatedAt()).isEqualTo(stamped);
    }

    Boolean nonGame() {
        return jdbc.queryForObject("SELECT non_game FROM games WHERE appid=570", Boolean.class);
    }

    // 벤치마크 툴, Wallpaper Engine 같은 앱이 Steam 에서 게임 유형으로 와서 추천에 섞였음
    @Test
    void upsertItem_softwareTagInTopThree_marksNonGame() {
        repo.upsertItem(item("desc", List.of(new AppTag("Benchmark", 500), new AppTag("Action", 400),
                new AppTag("Utilities", 300), new AppTag("Souls-like", 200)), 100));

        assertThat(nonGame()).isTrue();
    }

    // 순위가 낮게 붙은 소프트웨어 태그까지 거르면 진짜 게임이 빠짐
    @Test
    void upsertItem_softwareTagBelowTopThree_staysGame() {
        repo.upsertItem(item("desc", List.of(new AppTag("Action", 900), new AppTag("RPG", 800),
                new AppTag("Adventure", 700), new AppTag("Software", 600)), 100));

        assertThat(nonGame()).isFalse();
    }

    // 상위 3개는 입력 순서가 아니라 저장된 투표 수로 정함, 마이그레이션의 기존 데이터 판정과 같은 기준
    @Test
    void upsertItem_ranksTagsByVotes() {
        repo.upsertItem(item("desc", List.of(new AppTag("Software", 10), new AppTag("Action", 900),
                new AppTag("RPG", 800), new AppTag("Adventure", 700)), 100));

        assertThat(nonGame()).isFalse();
    }

    @Test
    void upsertItem_retagged_updatesNonGame_andEmptyTagsKeepIt() {
        repo.upsertItem(item("desc", List.of(new AppTag("Utilities", 900), new AppTag("Action", 100)), 100));
        assertThat(nonGame()).isTrue();

        // 태그가 비면 응답 누락일 수 있어 태그와 함께 판정도 지킴
        repo.upsertItem(item("desc", List.of(), 100));
        assertThat(nonGame()).isTrue();

        repo.upsertItem(item("desc", List.of(new AppTag("Action", 900), new AppTag("RPG", 800),
                new AppTag("Adventure", 700), new AppTag("Utilities", 100)), 100));
        assertThat(nonGame()).isFalse();
    }

    @Test
    void upsertItem_insertsGameReviewSummaryAndTags() {
        repo.upsertItem(item("desc", List.of(new AppTag("MOBA", 900), new AppTag("Strategy", 700)), 1450000));

        assertThat(jdbc.queryForObject("SELECT name FROM games WHERE appid=570", String.class)).isEqualTo("Dota 2");
        assertThat(jdbc.queryForObject("SELECT review_count FROM games WHERE appid=570", Integer.class)).isEqualTo(1450000);
        assertThat(jdbc.queryForObject("SELECT korean_support FROM games WHERE appid=570", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT release_date FROM games WHERE appid=570", LocalDate.class))
                .isEqualTo(LocalDate.of(2013, 7, 9));
        assertThat(jdbc.queryForObject("SELECT total_reviews FROM reviews WHERE appid=570", Integer.class)).isEqualTo(1450000);
        assertThat(jdbc.queryForObject("SELECT review_score FROM reviews WHERE appid=570", String.class)).isEqualTo("Very Positive");
        assertThat(votes("MOBA")).isEqualTo(900);
        assertThat(votes("Strategy")).isEqualTo(700);
    }

    @Test
    void upsertItem_rerun_replacesTagsAndUpdatesCounts_withoutDuplicates() {
        repo.upsertItem(item("desc", List.of(new AppTag("MOBA", 900), new AppTag("Strategy", 700)), 100));
        repo.upsertItem(item("desc", List.of(new AppTag("MOBA", 950), new AppTag("Free to Play", 10)), 200));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM games WHERE appid=570", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reviews WHERE appid=570", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT review_count FROM games WHERE appid=570", Integer.class)).isEqualTo(200);
        assertThat(votes("MOBA")).isEqualTo(950);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM game_tags gt JOIN games g ON g.id = gt.game_id WHERE g.appid = 570""",
                Integer.class)).isEqualTo(2);
    }

    @Test
    void upsertItem_duplicateTagNames_keepFirstWithoutError() {
        repo.upsertItem(item("desc", List.of(new AppTag("MOBA", 900), new AppTag("MOBA", 5), new AppTag("Strategy", 700)), 100));

        assertThat(votes("MOBA")).isEqualTo(900);
        assertThat(votes("Strategy")).isEqualTo(700);
    }

    @Test
    void upsertItem_emptyTags_keepsExistingTags() {
        repo.upsertItem(item("desc", List.of(new AppTag("MOBA", 900)), 100));
        repo.upsertItem(item("desc", List.of(), 100));

        assertThat(votes("MOBA")).isEqualTo(900);
    }

    @Test
    void upsertItem_preservesReviewTextAndDescription() {
        jdbc.update("INSERT INTO games (appid, name, description) VALUES (570, 'Old', 'keep me')");
        jdbc.update("INSERT INTO reviews (appid, total_reviews, positive_review_text, negative_review_text) "
                + "VALUES (570, 1, 'great', 'bad')");

        repo.upsertItem(item(null, List.of(new AppTag("MOBA", 1)), 300));

        assertThat(jdbc.queryForObject("SELECT description FROM games WHERE appid=570", String.class)).isEqualTo("keep me");
        assertThat(jdbc.queryForObject("SELECT name FROM games WHERE appid=570", String.class)).isEqualTo("Dota 2");
        assertThat(jdbc.queryForObject("SELECT positive_review_text FROM reviews WHERE appid=570", String.class)).isEqualTo("great");
        assertThat(jdbc.queryForObject("SELECT negative_review_text FROM reviews WHERE appid=570", String.class)).isEqualTo("bad");
        assertThat(jdbc.queryForObject("SELECT total_reviews FROM reviews WHERE appid=570", Integer.class)).isEqualTo(300);
    }

    static StoreItem sparse(Integer price, boolean isFree, Boolean korean) {
        return new StoreItem(570L, "Dota 2", null, null, isFree, korean, null, price,
                null, null, null, 100, null, null, List.of());
    }

    @Test
    void upsertItem_preservesNullableColumns() {
        jdbc.update("INSERT INTO games (appid, name, image_url, genres, developer, publisher) "
                + "VALUES (570, 'Old', 'https://old/img', 'RPG', 'OldDev', 'OldPub')");

        repo.upsertItem(sparse(null, false, null));

        assertThat(jdbc.queryForObject("SELECT image_url FROM games WHERE appid=570", String.class)).isEqualTo("https://old/img");
        assertThat(jdbc.queryForObject("SELECT genres FROM games WHERE appid=570", String.class)).isEqualTo("RPG");
        assertThat(jdbc.queryForObject("SELECT developer FROM games WHERE appid=570", String.class)).isEqualTo("OldDev");
        assertThat(jdbc.queryForObject("SELECT publisher FROM games WHERE appid=570", String.class)).isEqualTo("OldPub");
    }

    @Test
    void upsertItem_freeGame_clearsPrice_andKoreanFlagOverwritten() {
        jdbc.update("INSERT INTO games (appid, name, price, is_free, korean_support) VALUES (570, 'Old', 1999, false, true)");

        repo.upsertItem(sparse(null, true, false));

        assertThat(jdbc.queryForObject("SELECT price FROM games WHERE appid=570", Integer.class)).isNull();
        assertThat(jdbc.queryForObject("SELECT is_free FROM games WHERE appid=570", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT korean_support FROM games WHERE appid=570", Boolean.class)).isFalse();
    }

    @Test
    void upsertItem_missingLanguagesAndPrice_keepOldValues() {
        jdbc.update("INSERT INTO games (appid, name, price, is_free, korean_support) VALUES (570, 'Old', 1999, false, true)");

        repo.upsertItem(sparse(null, false, null));

        assertThat(jdbc.queryForObject("SELECT price FROM games WHERE appid=570", Integer.class)).isEqualTo(1999);
        assertThat(jdbc.queryForObject("SELECT korean_support FROM games WHERE appid=570", Boolean.class)).isTrue();
    }

    @Test
    void upsertItem_newGameWithNullKorean_storesFalse() {
        repo.upsertItem(sparse(null, false, null));

        assertThat(jdbc.queryForObject("SELECT korean_support FROM games WHERE appid=570", Boolean.class)).isFalse();
    }

    static StoreItem paid(Integer price, Integer original, Instant endAt, Integer deck, Integer machine) {
        return new StoreItem(570L, "Dota 2", "desc", "https://img/570", false, true, "Strategy",
                price, LocalDate.of(2013, 7, 9), "Valve", "Valve", 100, new BigDecimal("82.00"), "Very Positive",
                List.of(), original, endAt, deck, machine);
    }

    Map<String, Object> row() {
        return jdbc.queryForMap("""
                SELECT price, original_price, discount_end_at, deck_compat, machine_compat
                FROM games WHERE appid = 570""");
    }

    // 할인이 끝나 원래 가격 없이 가격만 오면 할인 칸을 비운다, 남겨 두면 끝난 할인이 계속 보인다
    @Test
    void upsertItem_discountEnds_clearsOriginalPriceAndEnd() {
        repo.upsertItem(paid(624, 2499, Instant.parse("2026-12-20T18:00:00Z"), 3, 2));
        assertThat(row()).containsEntry("price", 624).containsEntry("original_price", 2499)
                .containsEntry("deck_compat", 3).containsEntry("machine_compat", 2);
        assertThat(row().get("discount_end_at")).isNotNull();

        repo.upsertItem(paid(2499, null, null, 3, 2));
        assertThat(row()).containsEntry("price", 2499).containsEntry("original_price", null)
                .containsEntry("discount_end_at", null);
    }

    // 가격이 응답에서 빠진 날은 가격을 지키므로 그 가격의 할인 정보도 같이 지킨다, 호환 등급도 없으면 기존 값을 지킨다
    @Test
    void upsertItem_missingPriceAndPlatforms_keepsDiscountAndCompat() {
        repo.upsertItem(paid(624, 2499, Instant.parse("2026-12-20T18:00:00Z"), 3, 2));

        repo.upsertItem(paid(null, null, null, null, null));

        assertThat(row()).containsEntry("price", 624).containsEntry("original_price", 2499)
                .containsEntry("deck_compat", 3).containsEntry("machine_compat", 2);
        assertThat(row().get("discount_end_at")).isNotNull();
    }

    // 원화 패스는 이미 있는 게임만 고친다, 없는 appid 는 새로 만들지 않고 건너뛴다
    @Test
    void updateKrwPrices_updatesExistingGamesOnly() {
        repo.upsertItem(paid(624, 2499, null, null, null));

        int updated = repo.updateKrwPrices(List.of(
                new PriceOffer(570L, false, 675000, 2700000, Instant.parse("2027-01-04T18:00:00Z")),
                new PriceOffer(999999L, false, 100, null, null)));

        assertThat(updated).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT price_krw, original_price_krw FROM games WHERE appid = 570"))
                .containsEntry("price_krw", 675000).containsEntry("original_price_krw", 2700000);
        assertThat(jdbc.queryForObject("SELECT discount_end_at_krw FROM games WHERE appid = 570", java.sql.Timestamp.class))
                .isEqualTo(java.sql.Timestamp.from(Instant.parse("2027-01-04T18:00:00Z")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM games WHERE appid = 999999", Integer.class)).isZero();

        // 무료가 되면 원화 가격도 비운다
        repo.updateKrwPrices(List.of(new PriceOffer(570L, true, null, null, null)));
        assertThat(jdbc.queryForMap("SELECT price_krw, original_price_krw, discount_end_at_krw FROM games WHERE appid = 570"))
                .containsEntry("price_krw", null).containsEntry("original_price_krw", null)
                .containsEntry("discount_end_at_krw", null);
    }

    static StoreItem itemFor(long appid) {
        return new StoreItem(appid, "G" + appid, "desc", null, true, true, "Action",
                null, LocalDate.of(2020, 1, 1), "Dev", "Pub",
                100, new BigDecimal("90.00"), "Very Positive", List.of());
    }

    Boolean stale(long appid) {
        return jdbc.queryForObject("SELECT catalog_stale FROM games WHERE appid = ?", Boolean.class, appid);
    }

    // 다른 테스트가 커밋한 행이 공유 DB 에 남을 수 있어 돌려준 수는 표 전체의 stale 수와 견줌
    int staleTotal() {
        return jdbc.queryForObject("SELECT count(*) FROM games WHERE catalog_stale", Integer.class);
    }

    @Test
    void upsertItem_setsCatalogSeenAt() {
        repo.upsertItem(itemFor(570));
        assertThat(jdbc.queryForObject("SELECT catalog_seen_at FROM games WHERE appid = 570", java.sql.Timestamp.class))
                .isNotNull();
    }

    // 한 번도 안 보였거나 유예 기간보다 오래 안 보인 게임만 표시함, 최근 본 게임은 그대로 후보로 남김
    @Test
    void markStale_marksNeverSeenAndOld_keepsRecent() {
        repo.upsertItem(itemFor(570));
        repo.upsertItem(itemFor(571));
        repo.upsertItem(itemFor(572));
        jdbc.update("UPDATE games SET catalog_seen_at = NULL WHERE appid = 571");
        jdbc.update("UPDATE games SET catalog_seen_at = now() - interval '5 days' WHERE appid = 572");

        int marked = repo.markStale(Instant.now(), 3, 1.0);

        assertThat(stale(570)).isFalse();
        assertThat(stale(571)).isTrue();
        assertThat(stale(572)).isTrue();
        assertThat(marked).isEqualTo(staleTotal());
    }

    // Steam 이 하루 빠뜨렸다가 다시 준 게임은 다음 성공 실행에서 후보로 돌아와야 함
    @Test
    void markStale_seenAgain_clearsFlag() {
        repo.upsertItem(itemFor(570));
        jdbc.update("UPDATE games SET catalog_stale = true WHERE appid = 570");

        repo.upsertItem(itemFor(570));
        repo.markStale(Instant.now(), 3, 1.0);

        assertThat(stale(570)).isFalse();
    }

    // 응답 이상으로 대량 누락되면 새로 숨기지는 않고 실패로 남김, 다시 보인 게임의 복귀는 막지 않음
    @Test
    void markStale_overRatio_throwsWithoutNewFlags_butClearsSeenGames() {
        repo.upsertItem(itemFor(571));
        repo.upsertItem(itemFor(572));
        jdbc.update("UPDATE games SET catalog_stale = false, catalog_seen_at = NULL");
        repo.upsertItem(itemFor(570));
        jdbc.update("UPDATE games SET catalog_stale = true WHERE appid = 570");

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> repo.markStale(Instant.now(), 3, 0.5))
                .isInstanceOf(IllegalStateException.class);

        assertThat(stale(570)).isFalse();
        assertThat(stale(571)).isFalse();
        assertThat(stale(572)).isFalse();
    }

    // 이미 숨긴 행은 지우지 않아 계속 쌓이므로, 상한은 이번에 새로 숨길 행만 셈
    @Test
    void markStale_ratioCountsOnlyNewFlags() {
        repo.upsertItem(itemFor(571));
        jdbc.update("UPDATE games SET catalog_stale = true, catalog_seen_at = NULL");
        repo.upsertItem(itemFor(570));
        jdbc.update("UPDATE games SET catalog_stale = false WHERE appid = 570");

        int marked = repo.markStale(Instant.now(), 3, 0.2);

        assertThat(stale(570)).isFalse();
        assertThat(stale(571)).isTrue();
        assertThat(marked).isEqualTo(staleTotal());
    }

    // 저장이 실패해도 Steam 이 돌려준 게임이므로 본 시각만은 남겨 숨겨지지 않게 함
    @Test
    void markSeen_stampsCatalogSeenAt() {
        repo.upsertItem(itemFor(570));
        jdbc.update("UPDATE games SET catalog_seen_at = NULL WHERE appid = 570");

        repo.markSeen(570L);

        assertThat(jdbc.queryForObject("SELECT catalog_seen_at FROM games WHERE appid = 570", java.sql.Timestamp.class))
                .isNotNull();
    }
}
