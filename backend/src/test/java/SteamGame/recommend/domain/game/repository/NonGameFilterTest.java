package SteamGame.recommend.domain.game.repository;

import SteamGame.recommend.domain.game.entity.Game;
import SteamGame.recommend.domain.graph.GraphRepository;
import SteamGame.recommend.domain.graph.dto.GraphNeighbor;
import SteamGame.recommend.domain.taste.repository.TasteCandidate;
import SteamGame.recommend.domain.taste.repository.TasteCandidateRepository;
import SteamGame.recommend.infra.embedding.VectorLiterals;
import SteamGame.recommend.support.PostgresTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// 벤치마크 툴 같은 비게임 앱과 카탈로그에서 사라진 게임이 추천 결과에 섞였음, 후보를 뽑는 쿼리마다 빠지는지 같은 데이터로 확인함
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TasteCandidateRepository.class)
class NonGameFilterTest extends PostgresTestBase {

    private static final long GAME = 900L;
    private static final long OTHER_GAME = 901L;
    private static final long TOOL = 902L;
    private static final long STALE = 903L;
    private static final List<Long> NO_EXCLUDE = List.of(-1L);
    private static final List<String> SENTINEL = List.of("__none__");

    @Autowired GameRepository gameRepository;
    @Autowired TasteCandidateRepository tasteCandidateRepository;
    @Autowired JdbcTemplate jdbc;

    private String vec(int dim, double... head) {
        float[] v = new float[dim];
        for (int i = 0; i < head.length; i++) v[i] = (float) head[i];
        return VectorLiterals.toPgVector(v);
    }

    private void insert(long appid, String name, long tagId, double... head) {
        jdbc.update("""
                INSERT INTO games (appid, name, image_url, genres, review_count, embedding, tag_embedding)
                VALUES (?, ?, ?, 'Action', 100, CAST(? AS vector), CAST(? AS vector))""",
                appid, name, "img" + appid, vec(768, head), vec(320, head));
        jdbc.update("""
                INSERT INTO reviews (appid, total_reviews, positive_review_text, negative_review_text)
                VALUES (?, 100, 'good', 'bad')""", appid);
        jdbc.update("INSERT INTO game_tags (game_id, tag_id, votes) SELECT id, ?, 100 FROM games WHERE appid = ?",
                tagId, appid);
    }

    @BeforeEach
    void setUp() {
        Long action = jdbc.queryForObject("INSERT INTO tags (name) VALUES ('Action') RETURNING id", Long.class);
        insert(GAME, "Real Game", action, 1.0);
        insert(OTHER_GAME, "Other Game", action, 0.9, 0.1);
        // 질의 벡터와 가장 가깝게 둬서 필터가 빠지면 최근접 쿼리 맨 앞에 나오게 함
        insert(TOOL, "Benchmark Tool", action, 1.0, 0.01);
        jdbc.update("UPDATE games SET non_game = true WHERE appid = ?", TOOL);
        // 카탈로그에서 사라져 가격이 멈춘 게임도 같은 자리에서 빠져야 함, 역시 질의 벡터 바로 옆에 둠
        insert(STALE, "Stale Game", action, 1.0, 0.02);
        jdbc.update("UPDATE games SET catalog_stale = true WHERE appid = ?", STALE);
    }

    private List<Long> ids(List<Game> games) {
        return games.stream().map(Game::getAppid).toList();
    }

    @Test
    void newGameDefaultsToGame() {
        assertThat(jdbc.queryForObject("SELECT non_game FROM games WHERE appid = ?", Boolean.class, GAME)).isFalse();
    }

    @Test
    void tagQueries_skipNonGame() {
        assertThat(ids(gameRepository.findRandomGameByTags(List.of("Action"), 1L, 0, null, null, false, List.of())))
                .containsExactlyInAnyOrder(GAME, OTHER_GAME);
        assertThat(ids(gameRepository.findGamesByTagOverlap(List.of("Action"), 0, null, null, NO_EXCLUDE)))
                .containsExactlyInAnyOrder(GAME, OTHER_GAME);
        assertThat(ids(gameRepository.findRandomGamesWithoutTags(0, null, null)))
                .containsExactlyInAnyOrder(GAME, OTHER_GAME);
        assertThat(ids(gameRepository.findReviewGuessCandidates(0)))
                .containsExactlyInAnyOrder(GAME, OTHER_GAME);
    }

    @Test
    void vectorQueries_skipNonGame() {
        String q768 = vec(768, 1.0);
        assertThat(ids(gameRepository.findNearestByVector(q768, 0, null, null, NO_EXCLUDE, 0, false, SENTINEL, 10)))
                .containsExactly(GAME, OTHER_GAME);
        assertThat(ids(gameRepository.findNearestByTagVector(vec(320, 1.0), 0, null, null, NO_EXCLUDE, 0, 10)))
                .containsExactly(GAME, OTHER_GAME);
        assertThat(ids(gameRepository.findMatchNearest(q768, 0, null, null, null, false, SENTINEL,
                NO_EXCLUDE, 0, false, SENTINEL, 10)))
                .containsExactly(GAME, OTHER_GAME);
        assertThat(ids(gameRepository.findMatchByQuality(0, null, null, null, false, SENTINEL,
                NO_EXCLUDE, 0, false, SENTINEL, 10)))
                .containsExactlyInAnyOrder(GAME, OTHER_GAME);
    }

    @Test
    void tasteCandidates_skipNonGame() {
        List<TasteCandidate> result = tasteCandidateRepository.findCandidates(
                List.of("Action"), List.of(1.0), 0, null, null, List.of(), 10);

        assertThat(result).extracting(TasteCandidate::appid).containsExactlyInAnyOrder(GAME, OTHER_GAME);
    }

    @Test
    void graphNeighbors_skipNonGame() {
        List<GraphNeighbor> result = new GraphRepository(jdbc).findNeighbors(GAME, 10);

        assertThat(result).extracting(GraphNeighbor::appid).containsExactly(OTHER_GAME);
    }
}
