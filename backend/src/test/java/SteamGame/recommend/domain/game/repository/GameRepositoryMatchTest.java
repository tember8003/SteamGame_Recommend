package SteamGame.recommend.domain.game.repository;

import SteamGame.recommend.domain.game.entity.Game;
import SteamGame.recommend.domain.game.entity.GameTag;
import SteamGame.recommend.domain.recommendation.MatchConstants;
import SteamGame.recommend.domain.tag.entity.Tag;
import SteamGame.recommend.infra.embedding.VectorLiterals;
import SteamGame.recommend.support.PostgresTestBase;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class GameRepositoryMatchTest extends PostgresTestBase {

    private static final List<String> SENTINEL = List.of("__none__");
    private static final List<String> COOP_TAGS = MatchConstants.COOP_TAGS;

    private static final long A = 400L; // price 999, Co-op, 임베딩이 질의와 동일 방향
    private static final long B = 401L; // price 5999, Co-op
    private static final long C = 402L; // price null, Co-op
    private static final long D = 403L; // free, Singleplayer

    private String qNear;

    @Autowired GameRepository gameRepository;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;

    private Game persistGame(long appid, String name, Integer price, boolean free, int reviewCount) {
        Game g = new Game();
        g.setAppid(appid);
        g.setName(name);
        g.setPrice(price);
        g.setFree(free);
        g.setReviewCount(reviewCount);
        em.persist(g);
        return g;
    }

    private Tag persistTag(String name) {
        Tag t = new Tag();
        t.setName(name);
        em.persist(t);
        return t;
    }

    private void link(Game g, Tag t) {
        GameTag gt = new GameTag();
        gt.setGame(g);
        gt.setTag(t);
        gt.setVotes(1);
        em.persist(gt);
    }

    private void review(long appid, int total) {
        jdbc.update("INSERT INTO reviews (appid, total_reviews) VALUES (?, ?)", appid, total);
    }

    // head 성분만 채운 768차원 벡터 리터럴
    private String vec(double... head) {
        float[] v = new float[768];
        for (int i = 0; i < head.length; i++) v[i] = (float) head[i];
        return VectorLiterals.toPgVector(v);
    }

    private void embed(long appid, double... head) {
        jdbc.update("UPDATE games SET embedding = CAST(? AS vector) WHERE appid = ?", vec(head), appid);
    }

    private List<Long> ids(List<Game> games) {
        return games.stream().map(Game::getAppid).collect(Collectors.toList());
    }

    @BeforeEach
    void setUp() {
        Tag coop = persistTag("Co-op");
        Tag singleplayer = persistTag("Singleplayer");

        Game a = persistGame(A, "A-cheap", 999, false, 500);
        Game b = persistGame(B, "B-expensive", 5999, false, 300);
        Game c = persistGame(C, "C-noPrice", null, false, 200);
        Game d = persistGame(D, "D-free", 0, true, 100);
        em.flush();

        link(a, coop);
        link(b, coop);
        link(c, coop);
        link(d, singleplayer);
        em.flush();

        review(A, 100);
        review(B, 100);
        review(C, 100);
        review(D, 100);

        embed(A, 1.0);
        embed(B, 0.0, 1.0);
        embed(C, 0.5, 0.5);
        embed(D, -1.0);

        qNear = vec(1.0);
    }

    @Test
    void budgetCutsAbovePriceButKeepsFree() {
        List<Game> r = gameRepository.findMatchByQuality(0, null, null, 2000, false, SENTINEL,
                List.of(-1L), 0, false, SENTINEL, 50);

        assertThat(ids(r)).contains(A).contains(D).doesNotContain(B).doesNotContain(C);
    }

    @Test
    void nullBudgetKeepsNullPrice() {
        List<Game> r = gameRepository.findMatchByQuality(0, null, null, null, false, SENTINEL,
                List.of(-1L), 0, false, SENTINEL, 50);

        assertThat(ids(r)).contains(C);
    }

    @Test
    void coopFilterRequiresCoopTag() {
        List<Game> r = gameRepository.findMatchByQuality(0, null, null, null, true, COOP_TAGS,
                List.of(-1L), 0, false, SENTINEL, 50);

        assertThat(ids(r)).doesNotContain(D);
    }

    @Test
    void nearestOrdersByEmbeddingDistance() {
        List<Game> r = gameRepository.findMatchNearest(qNear, 0, null, null, null, false, SENTINEL,
                List.of(-1L), 0, false, SENTINEL, 50);

        assertThat(r.get(0).getAppid()).isEqualTo(A);
    }

    @Test
    void qualityOrdersByReviewCountDesc() {
        List<Game> r = gameRepository.findMatchByQuality(0, null, null, null, false, SENTINEL,
                List.of(-1L), 0, false, SENTINEL, 50);

        assertThat(r.get(0).getReviewCount()).isGreaterThanOrEqualTo(r.get(1).getReviewCount());
    }

    // 추가 필터만 바꿔 품질 정렬을 부름, 나머지는 필터 없음
    private List<Long> quality(Integer budget, boolean budgetKrw, boolean onSale, boolean saleKrw,
                               boolean deckOk, boolean hiddenGem) {
        return ids(gameRepository.findMatchByQualityFiltered(0, null, null, budget, budgetKrw, false, SENTINEL,
                List.of(-1L), 0, false, SENTINEL, SENTINEL, 0, onSale, saleKrw, deckOk, hiddenGem, 2000, 90, 50));
    }

    // 두 통화에 같은 종료 시각을 넣는다, 통화별로 다른 경우는 테스트에서 따로 고친다
    private void sale(long appid, Integer usdOriginal, Integer krwOriginal, String endAt) {
        jdbc.update("""
                UPDATE games SET original_price = ?, original_price_krw = ?,
                    discount_end_at = CAST(? AS timestamptz), discount_end_at_krw = CAST(? AS timestamptz)
                WHERE appid = ?""", usdOriginal, krwOriginal, endAt, endAt, appid);
    }

    // 원화 할인만 끝났으면 원화 세일 필터에서만 빠진다
    @Test
    void onSale_usesCurrencySpecificEnd() {
        sale(A, 1999, 50000, "2999-01-01T00:00:00Z");
        jdbc.update("UPDATE games SET discount_end_at_krw = CAST('2000-01-01T00:00:00Z' AS timestamptz) WHERE appid = ?", A);

        assertThat(quality(null, false, true, false, false, false)).contains(A);
        assertThat(quality(null, false, true, true, false, false)).doesNotContain(A);
    }

    // 할인 중이고 아직 끝나지 않은 게임만 남긴다, 종료 시각이 지난 할인은 수집 전이라도 뺀다
    @Test
    void onSale_keepsOnlyActiveDiscountsInChosenCurrency() {
        sale(A, 1999, null, "2999-01-01T00:00:00Z");
        sale(B, 9999, 90000, "2000-01-01T00:00:00Z");
        sale(C, null, 50000, null);

        assertThat(quality(null, false, true, false, false, false))
                .contains(A).doesNotContain(B).doesNotContain(C).doesNotContain(D);
        // 원화 기준이면 원화 칸에 원래 가격이 있는 C 만 남는다, 종료 시각을 모르는 할인은 할인 중으로 본다
        assertThat(quality(null, false, true, true, false, false))
                .contains(C).doesNotContain(A).doesNotContain(B);
    }

    // 원화 예산은 원화 칸과 비교하고, 끝난 할인은 원래 가격으로 본다
    @Test
    void krwBudget_comparesKrwPrice_andIgnoresExpiredSalePrice() {
        jdbc.update("UPDATE games SET price_krw = 1000000 WHERE appid = ?", A);
        sale(A, 1999, 5000000, "2000-01-01T00:00:00Z");
        jdbc.update("UPDATE games SET price_krw = 1500000 WHERE appid = ?", B);

        assertThat(quality(2000000, true, false, false, false, false))
                .contains(B).contains(D).doesNotContain(A).doesNotContain(C);
    }

    // 스팀 덱에서 플레이 가능(2) 이상만 남기고, 등급을 모르는 게임은 뺀다
    @Test
    void deckOk_keepsPlayableOrVerified() {
        jdbc.update("UPDATE games SET deck_compat = 3 WHERE appid = ?", A);
        jdbc.update("UPDATE games SET deck_compat = 2 WHERE appid = ?", B);
        jdbc.update("UPDATE games SET deck_compat = 1 WHERE appid = ?", C);

        assertThat(quality(null, false, false, false, true, false))
                .contains(A).contains(B).doesNotContain(C).doesNotContain(D);
    }

    // 리뷰 2000개 이하이면서 긍정 90% 이상만 숨은 명작으로 본다
    @Test
    void hiddenGem_keepsFewReviewsAndHighPositive() {
        jdbc.update("UPDATE reviews SET positive_percentage = 95 WHERE appid = ?", A);
        jdbc.update("UPDATE reviews SET positive_percentage = 80 WHERE appid = ?", B);
        jdbc.update("UPDATE reviews SET total_reviews = 5000, positive_percentage = 97 WHERE appid = ?", C);

        assertThat(quality(null, false, false, false, false, true))
                .contains(A).doesNotContain(B).doesNotContain(C).doesNotContain(D);
    }

    @Test
    void nearestFiltered_appliesSameFilters() {
        sale(B, 9999, null, "2999-01-01T00:00:00Z");

        List<Game> r = gameRepository.findMatchNearestFiltered(qNear, 0, null, null, null, false, false, SENTINEL,
                List.of(-1L), 0, false, SENTINEL, SENTINEL, 0, true, false, false, false, 2000, 90, 50);

        assertThat(ids(r)).contains(B).doesNotContain(A);
    }

    // includeTags 에 지정한 태그를 모두 가진 게임만 남긴다(품질 정렬과 임베딩 최근접 모두)
    @Test
    void includeTags_requiresAllSpecifiedTags() {
        Tag twoHalfD = persistTag("2.5D");
        Tag puzzle = persistTag("Puzzle");
        Game a = gameRepository.findByAppid(A).orElseThrow();
        Game b = gameRepository.findByAppid(B).orElseThrow();
        link(a, twoHalfD);
        link(a, puzzle);
        link(b, twoHalfD);
        em.flush();

        List<Game> singleTag = gameRepository.findMatchByQualityFiltered(0, null, null, null, false, false, SENTINEL,
                List.of(-1L), 0, false, SENTINEL, List.of("2.5D"), 1, false, false, false, false, 2000, 90, 50);
        assertThat(ids(singleTag)).containsExactlyInAnyOrder(A, B);

        List<Game> bothTagsQuality = gameRepository.findMatchByQualityFiltered(0, null, null, null, false, false, SENTINEL,
                List.of(-1L), 0, false, SENTINEL, List.of("2.5D", "Puzzle"), 2, false, false, false, false, 2000, 90, 50);
        assertThat(ids(bothTagsQuality)).containsExactly(A);

        List<Game> bothTagsNearest = gameRepository.findMatchNearestFiltered(qNear, 0, null, null, null, false, false, SENTINEL,
                List.of(-1L), 0, false, SENTINEL, List.of("2.5D", "Puzzle"), 2, false, false, false, false, 2000, 90, 50);
        assertThat(ids(bothTagsNearest)).containsExactly(A);
    }
}
