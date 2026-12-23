package SteamGame.recommend.infra.embedding;

import SteamGame.recommend.support.PostgresTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class EmbeddingRepositoryTest extends PostgresTestBase {

    @Autowired JdbcTemplate jdbc;
    EmbeddingRepository repo;

    @BeforeEach
    void setUp() {
        repo = new EmbeddingRepository(jdbc);
    }

    private void game(long appid, String name) {
        jdbc.update("INSERT INTO games (appid, name, review_count) VALUES (?, ?, 100)", appid, name);
    }

    private float[] vec(double... head) {
        float[] v = new float[768];
        for (int i = 0; i < head.length; i++) v[i] = (float) head[i];
        return v;
    }

    @Test
    void updateThenFind_roundTripsEmbedding() {
        game(300L, "G");
        repo.updateEmbedding(300L, vec(1.0, 0.5));

        float[] back = repo.findEmbeddingByAppid(300L);

        assertThat(back).isNotNull();
        assertThat(back).hasSize(768);
        assertThat(back[0]).isEqualTo(1.0f);
        assertThat(back[1]).isEqualTo(0.5f);
    }

    @Test
    void findEmbedding_returnsNull_whenAbsent() {
        game(301L, "NoEmb");
        assertThat(repo.findEmbeddingByAppid(301L)).isNull();
    }

    @Test
    void findMeanEmbedding_componentWiseAverage_ignoringUnembedded() {
        game(310L, "A");
        game(311L, "B");
        game(312L, "NoEmb");
        repo.updateEmbedding(310L, vec(0.0, 2.0));
        repo.updateEmbedding(311L, vec(2.0, 4.0));
        // 312 는 임베딩 없음 → 평균에서 제외

        float[] mean = repo.findMeanEmbeddingByAppids(List.of(310L, 311L, 312L));

        assertThat(mean).isNotNull();
        assertThat(mean[0]).isEqualTo(1.0f);   // (0+2)/2
        assertThat(mean[1]).isEqualTo(3.0f);   // (2+4)/2
    }

    @Test
    void findMeanEmbedding_returnsNull_whenNoneEmbeddedOrEmptyInput() {
        game(320L, "X");
        assertThat(repo.findMeanEmbeddingByAppids(List.of(320L))).isNull();
        assertThat(repo.findMeanEmbeddingByAppids(List.of())).isNull();
    }

    @Test
    void findEmbeddings_returnsVectors_skipsUnembedded() {
        game(340L, "A");
        game(341L, "B");
        game(342L, "NoEmb");
        repo.updateEmbedding(340L, vec(1.0, 2.0));
        repo.updateEmbedding(341L, vec(3.0, 4.0));
        // 342 는 임베딩 없음 → 맵에서 빠짐

        Map<Long, float[]> map = repo.findEmbeddingsByAppids(List.of(340L, 341L, 342L));

        assertThat(map).containsOnlyKeys(340L, 341L);
        assertThat(map.get(340L)[0]).isEqualTo(1.0f);
        assertThat(map.get(340L)[1]).isEqualTo(2.0f);
        assertThat(map.get(341L)[0]).isEqualTo(3.0f);
    }

    @Test
    void findEmbeddings_emptyInput_returnsEmptyMap() {
        assertThat(repo.findEmbeddingsByAppids(List.of())).isEmpty();
    }

    @Test
    void findNeighborAppids_returnsNearestFirst_excludesSeedAndUnembedded() {
        game(350L, "Seed");
        game(351L, "Near");
        game(352L, "Far");
        game(353L, "NoEmb");
        repo.updateEmbedding(350L, vec(1.0, 0.0));
        repo.updateEmbedding(351L, vec(0.9, 0.1));    // seed 와 가까움
        repo.updateEmbedding(352L, vec(-1.0, 0.0));   // seed 와 반대라 멈
        // 353 은 임베딩 없음 → 결과에서 빠짐

        List<Long> neighbors = repo.findNeighborAppids(350L, 10);

        assertThat(neighbors).containsExactly(351L, 352L);   // 가까운 순, seed 350 제외, 353 제외
    }

    @Test
    void findNeighborAppids_respectsLimit_andEmptyWhenSeedUnembeddedOrKNonPositive() {
        game(360L, "Seed");
        game(361L, "A");
        game(362L, "B");
        game(363L, "NoEmbSeed");
        repo.updateEmbedding(360L, vec(1.0, 0.0));
        repo.updateEmbedding(361L, vec(0.9, 0.1));
        repo.updateEmbedding(362L, vec(0.8, 0.2));

        assertThat(repo.findNeighborAppids(360L, 1)).hasSize(1);      // LIMIT 적용
        assertThat(repo.findNeighborAppids(363L, 10)).isEmpty();      // seed 임베딩 없음
        assertThat(repo.findNeighborAppids(360L, 0)).isEmpty();       // k<=0 방어
    }

    @Test
    void findEmbeddingTexts_returnsLiteralsForEmbedded_skipsUnembedded() {
        game(370L, "A");
        game(371L, "B");
        game(372L, "NoEmb");
        repo.updateEmbedding(370L, vec(1.0, 2.0));
        repo.updateEmbedding(371L, vec(3.0, 4.0));
        // 372 는 임베딩 없음 → 맵에서 빠짐

        Map<Long, String> texts = repo.findEmbeddingTextsByAppids(List.of(370L, 371L, 372L));

        assertThat(texts).containsOnlyKeys(370L, 371L);
        // 배치로 읽은 리터럴을 그대로 이웃 조회에 넣으면 시드로 읽는 경로와 결과가 같아야 함
        assertThat(repo.findNeighborAppids(texts.get(370L), 370L, 10))
                .isEqualTo(repo.findNeighborAppids(370L, 10));
    }

    @Test
    void findEmbeddingTexts_emptyInput_returnsEmptyMap() {
        assertThat(repo.findEmbeddingTextsByAppids(List.of())).isEmpty();
    }

    @Test
    void findNeighborAppids_withProvidedVector_returnsNeighbors_guardsNullAndNonPositiveK() {
        game(380L, "Seed");
        game(381L, "A");
        repo.updateEmbedding(380L, vec(1.0, 0.0));
        repo.updateEmbedding(381L, vec(0.9, 0.1));
        String seedVec = repo.findEmbeddingTextsByAppids(List.of(380L)).get(380L);

        assertThat(repo.findNeighborAppids(seedVec, 380L, 10)).containsExactly(381L); // seed 제외, 이웃 반환
        assertThat(repo.findNeighborAppids(null, 380L, 10)).isEmpty();                // 벡터 null 방어
        assertThat(repo.findNeighborAppids(seedVec, 380L, 0)).isEmpty();              // k<=0 방어
    }

    @Test
    void selectNextToEmbed_picksUnembedded_skipsEmbedded() {
        game(330L, "Needs");
        game(331L, "Has");
        repo.updateEmbedding(331L, vec(1.0));

        List<Long> next = repo.selectNextToEmbed(50);

        assertThat(next).contains(330L);
        assertThat(next).doesNotContain(331L);
    }

    // 리뷰 50개 미만 게임은 인디 칸만 쓰고 그쪽은 다른 벡터 표를 씀, Gemini 무료 한도를 여기에 쓰지 않음
    @Test
    void selectNextToEmbed_skipsBelowFloor() {
        game(390L, "Small");
        game(391L, "SmallStale");
        repo.updateEmbedding(391L, vec(1.0));
        jdbc.update("UPDATE games SET review_count = 10 WHERE appid = 390");
        jdbc.update("UPDATE games SET review_count = 49, content_updated_at = now() + interval '1 day' WHERE appid = 391");

        assertThat(repo.selectNextToEmbed(50)).doesNotContain(390L, 391L);
    }

    @Test
    void selectNextToEmbed_ordersByReviewCount() {
        game(340L, "FewReviews");
        game(341L, "ManyReviews");
        jdbc.update("UPDATE games SET review_count = 60 WHERE appid = 340");
        jdbc.update("UPDATE games SET review_count = 90000 WHERE appid = 341");

        List<Long> next = repo.selectNextToEmbed(50);

        assertThat(next.indexOf(341L)).isLessThan(next.indexOf(340L));
    }

    @Test
    void selectNextToEmbed_putsUnembeddedBeforeStale_evenWithFewerReviews() {
        game(350L, "NewFew");
        game(351L, "StalePopular");
        jdbc.update("UPDATE games SET review_count = 60 WHERE appid = 350");
        repo.updateEmbedding(351L, vec(1.0));
        jdbc.update("UPDATE games SET review_count = 900000, content_updated_at = now() + interval '1 day' WHERE appid = 351");

        List<Long> next = repo.selectNextToEmbed(50);

        assertThat(next).contains(350L, 351L);
        assertThat(next.indexOf(350L)).isLessThan(next.indexOf(351L));
    }

    // 상세 수집은 리뷰 본문만 받고 last_crawled_at 을 찍는다, 임베딩 글(이름, 장르, 태그, 설명)과 무관해 다시 임베딩하지 않는다
    // 예전에는 이 시각을 기준으로 삼아 같은 글을 하루 약 1,000개씩 다시 임베딩하며 Gemini 무료 한도를 다 썼다
    @Test
    void selectNextToEmbed_ignoresReviewOnlyCrawl() {
        game(360L, "ReviewOnly");
        repo.updateEmbedding(360L, vec(1.0));
        jdbc.update("UPDATE games SET last_crawled_at = now() + interval '1 day' WHERE appid = 360");

        assertThat(repo.selectNextToEmbed(50)).doesNotContain(360L);
    }

    // 배치가 내용을 읽은 뒤 Gemini 호출 사이에 카탈로그가 내용을 바꾼 경우, 임베딩 시각이 읽은 시각이라 다음 실행에서 다시 고른다
    @Test
    void contentChangedWhileEmbedding_isPickedAgain() {
        game(380L, "Racy");
        java.time.OffsetDateTime readAt = java.time.OffsetDateTime.now().minusMinutes(5);
        jdbc.update("UPDATE games SET content_updated_at = now() - interval '1 minute' WHERE appid = 380");

        repo.updateEmbedding(380L, vec(1.0), readAt);

        assertThat(repo.selectNextToEmbed(50)).contains(380L);
    }

    @Test
    void selectNextToEmbed_picksGamesWhoseContentChangedAfterEmbedding() {
        game(370L, "ChangedAfter");
        game(371L, "ChangedBefore");
        repo.updateEmbedding(370L, vec(1.0));
        repo.updateEmbedding(371L, vec(1.0));
        jdbc.update("UPDATE games SET content_updated_at = embedding_updated_at + interval '1 minute' WHERE appid = 370");
        jdbc.update("UPDATE games SET content_updated_at = embedding_updated_at - interval '1 minute' WHERE appid = 371");

        List<Long> next = repo.selectNextToEmbed(50);

        assertThat(next).contains(370L);
        assertThat(next).doesNotContain(371L);
    }
}
