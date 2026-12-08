package SteamGame.recommend.domain.game.repository;

import SteamGame.recommend.domain.game.entity.Game;
import SteamGame.recommend.domain.game.entity.GameTag;
import SteamGame.recommend.domain.tag.entity.Tag;
import SteamGame.recommend.support.PostgresTestBase;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class GameRepositoryPostgresTest extends PostgresTestBase {

    @Autowired GameRepository gameRepository;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;

    private Game persistGame(long appid, String name, boolean korean, boolean free) {
        Game g = new Game();
        g.setAppid(appid);
        g.setName(name);
        g.setKoreanSupport(korean);
        g.setFree(free);
        g.setReviewCount(100);
        em.persist(g);
        return g;
    }

    private Tag persistTag(String name) {
        Tag t = new Tag();
        t.setName(name);
        em.persist(t);
        return t;
    }

    private void link(Game g, Tag t, int votes) {
        GameTag gt = new GameTag();
        gt.setGame(g);
        gt.setTag(t);
        gt.setVotes(votes);
        em.persist(gt);
    }

    private void persistReview(long appid, int totalReviews) {
        jdbc.update("INSERT INTO reviews (appid, total_reviews) VALUES (?, ?)", appid, totalReviews);
    }

    @Test
    void findRandomGameByTags_returnsGameMatchingSingleTag_onPostgres() {
        Game g = persistGame(10L, "Hades", true, false);
        Tag roguelike = persistTag("Roguelike");
        link(g, roguelike, 4200);
        persistReview(10L, 100);
        em.flush();

        List<Game> result = gameRepository.findRandomGameByTags(
                List.of("Roguelike"), 1L, 50,
                null, null, false, List.of());

        assertThat(result).extracting(Game::getAppid).contains(10L);
    }

    private static final List<String> TEN_TAGS = List.of("Co-op", "Survival", "Cute", "Open World", "Crafting",
            "Building", "Exploration", "Pixel Graphics", "Sandbox", "Indie");

    @Test
    void tagOverlap_ranksMoreSharedTagsFirst() {
        Tag coop = persistTag("Co-op");
        Tag survival = persistTag("Survival");
        Tag cute = persistTag("Cute");
        Tag racing = persistTag("Racing");
        Game three = persistGame(30L, "Three Shared", false, false);
        link(three, coop, 10);
        link(three, survival, 10);
        link(three, cute, 10);
        Game two = persistGame(31L, "Two Shared", false, false);
        link(two, coop, 10);
        link(two, survival, 10);
        persistReview(30L, 100);
        persistReview(31L, 100);
        // 겹침이 1개인 게임을 여럿 두어 정렬이 빠지면 앞 두 자리가 우연히 맞을 확률을 1/42 로 낮춘다
        for (long appid = 33L; appid <= 37L; appid++) {
            Game one = persistGame(appid, "One Shared " + appid, false, false);
            link(one, coop, 10);
            persistReview(appid, 100);
        }
        Game none = persistGame(32L, "None Shared", false, false);
        link(none, racing, 10);
        persistReview(32L, 100);
        em.flush();

        List<Game> result = gameRepository.findGamesByTagOverlap(TEN_TAGS, 50, null, null, List.of(-1L));

        assertThat(result).extracting(Game::getAppid).startsWith(30L, 31L).hasSize(7).doesNotContain(32L);
    }

    @Test
    void tagOverlap_respectsExcludeAppidsAndKoreanFilter() {
        Tag coop = persistTag("Co-op");
        Game korean = persistGame(40L, "Korean", true, false);
        Game english = persistGame(41L, "English Only", false, false);
        Game excluded = persistGame(42L, "Excluded", true, false);
        link(korean, coop, 10);
        link(english, coop, 10);
        link(excluded, coop, 10);
        persistReview(40L, 100);
        persistReview(41L, 100);
        persistReview(42L, 100);
        em.flush();

        List<Game> result = gameRepository.findGamesByTagOverlap(TEN_TAGS, 50, true, null, List.of(42L));

        assertThat(result).extracting(Game::getAppid).contains(40L).doesNotContain(41L, 42L);
    }

    @Test
    void tagOverlap_worksWithSentinelExcludeList() {
        Tag coop = persistTag("Co-op");
        Game g = persistGame(50L, "Coop Game", false, false);
        link(g, coop, 10);
        persistReview(50L, 100);
        em.flush();

        List<Game> result = gameRepository.findGamesByTagOverlap(List.of("Co-op"), 50, null, null, List.of(-1L));

        assertThat(result).extracting(Game::getAppid).contains(50L);
    }

    @Test
    void gameTagVotes_arePersistedAndReadable() {
        Game g = persistGame(20L, "Slay the Spire", false, false);
        Tag cardGame = persistTag("Card Game");
        link(g, cardGame, 3100);
        em.flush();
        em.clear();

        Integer votes = jdbc.queryForObject(
                "SELECT votes FROM game_tags gt JOIN games g ON g.id = gt.game_id WHERE g.appid = 20",
                Integer.class);

        assertThat(votes).isEqualTo(3100);
    }
}
