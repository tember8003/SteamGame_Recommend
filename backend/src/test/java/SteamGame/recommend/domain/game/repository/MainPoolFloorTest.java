package SteamGame.recommend.domain.game.repository;

import SteamGame.recommend.domain.game.MainPool;
import SteamGame.recommend.domain.game.entity.Game;
import SteamGame.recommend.domain.graph.GraphRepository;
import SteamGame.recommend.domain.graph.dto.GraphNeighbor;
import SteamGame.recommend.domain.graph.dto.GraphNode;
import SteamGame.recommend.domain.taste.repository.TasteCandidate;
import SteamGame.recommend.domain.taste.repository.TasteCandidateRepository;
import SteamGame.recommend.infra.embedding.EmbeddingRepository;
import SteamGame.recommend.infra.embedding.VectorLiterals;
import SteamGame.recommend.support.PostgresTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// 리뷰 3~49개 게임도 games 표에 들어오므로, 기존 추천 흐름은 요청값이 0 이어도 리뷰 50개 미만 게임을 고르지 않아야 함
// 후보를 뽑는 쿼리를 새로 만들면 여기에도 더함
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TasteCandidateRepository.class)
class MainPoolFloorTest extends PostgresTestBase {

    private static final long GAME = 900L;
    private static final long OTHER_GAME = 901L;
    private static final long INDIE = 902L;
    private static final long DROPPED = 903L;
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

    private void insert(long appid, String name, int reviews, long tagId, double... head) {
        jdbc.update("""
                INSERT INTO games (appid, name, image_url, genres, review_count, embedding, tag_embedding)
                VALUES (?, ?, ?, 'Action', ?, CAST(? AS vector), CAST(? AS vector))""",
                appid, name, "img" + appid, reviews, vec(768, head), vec(320, head));
        jdbc.update("""
                INSERT INTO reviews (appid, total_reviews, positive_review_text, negative_review_text)
                VALUES (?, ?, 'good', 'bad')""", appid, reviews);
        jdbc.update("INSERT INTO game_tags (game_id, tag_id, votes) SELECT id, ?, 100 FROM games WHERE appid = ?",
                tagId, appid);
    }

    @BeforeEach
    void setUp() {
        Long action = jdbc.queryForObject("INSERT INTO tags (name) VALUES ('Action') RETURNING id", Long.class);
        insert(GAME, "Real Game", 100, action, 1.0);
        insert(OTHER_GAME, "Other Game", 100, action, 0.9, 0.1);
        // 질의 벡터와 가장 가깝게 둬서 하한이 빠지면 최근접 쿼리 맨 앞에 나오게 함
        insert(INDIE, "Indie Game", 10, action, 1.0, 0.01);
        // 리뷰가 50 아래로 떨어진 기존 게임은 예전에 만든 벡터가 남아 있음, 벡터 유무로는 걸러지지 않음
        insert(DROPPED, "Dropped Game", 40, action, 1.0, 0.02);
    }

    private List<Long> ids(List<Game> games) {
        return games.stream().map(Game::getAppid).toList();
    }

    @Test
    void tagQueries_keepFloor() {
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
    void vectorQueries_keepFloor() {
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
    void tasteCandidates_keepFloor() {
        List<TasteCandidate> result = tasteCandidateRepository.findCandidates(
                List.of("Action"), List.of(1.0), 0, null, null, List.of(), 10);

        assertThat(result).extracting(TasteCandidate::appid).containsExactlyInAnyOrder(GAME, OTHER_GAME);
    }

    @Test
    void graphNeighbors_keepFloor() {
        List<GraphNeighbor> result = new GraphRepository(jdbc).findNeighbors(GAME, 10);

        assertThat(result).extracting(GraphNeighbor::appid).containsExactly(OTHER_GAME);
    }

    @Test
    void graphSearch_keepFloor() {
        List<GraphNode> result = new GraphRepository(jdbc).searchByName("Game", 10);

        assertThat(result).extracting(GraphNode::appid).containsExactlyInAnyOrder(GAME, OTHER_GAME);
    }

    @Test
    void neighborAppids_keepFloor() {
        assertThat(new EmbeddingRepository(jdbc).findNeighborAppids(GAME, 10)).containsExactly(OTHER_GAME);
    }

    // 자동완성에서 고른 게임이 시드가 되므로 이름 검색도 리뷰 50개 이상만 보임
    @Test
    void nameSearch_keepFloor() {
        List<Game> hits = gameRepository.findByNameStartingWithIgnoreCaseAndReviewCountGreaterThanEqual(
                "", MainPool.MIN_REVIEWS, PageRequest.of(0, 10));

        assertThat(ids(hits)).containsExactlyInAnyOrder(GAME, OTHER_GAME);
    }

    @Test
    void requestAboveFloor_stillApplies() {
        assertThat(gameRepository.findRandomGamesWithoutTags(200, null, null)).isEmpty();
    }
}
