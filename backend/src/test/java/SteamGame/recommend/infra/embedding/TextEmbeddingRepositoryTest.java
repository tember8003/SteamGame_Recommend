package SteamGame.recommend.infra.embedding;

import SteamGame.recommend.support.PostgresTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// game_text_embeddings 표와 인디 칸 최근접 조회(구간, 긍정 비율, 필터, 반복 탐색 설정, 노출 제약)를 검증함
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TextEmbeddingRepository.class)
class TextEmbeddingRepositoryTest extends PostgresTestBase {

    private static final long SEED = 880_000L;

    @Autowired TextEmbeddingRepository repo;
    @Autowired JdbcTemplate jdbc;

    private String vec(double... head) {
        float[] v = new float[1024];
        for (int i = 0; i < head.length; i++) v[i] = (float) head[i];
        return VectorLiterals.toPgVector(v);
    }

    private void insert(long appid, int totalReviews, BigDecimal positive,
                        boolean korean, boolean free, boolean nonGame, boolean stale, double... head) {
        jdbc.update("""
                INSERT INTO games (appid, name, image_url, genres, review_count,
                                   korean_support, is_free, non_game, catalog_stale)
                VALUES (?, ?, ?, 'Indie', ?, ?, ?, ?, ?)""",
                appid, "Game " + appid, "img" + appid, totalReviews, korean, free, nonGame, stale);
        jdbc.update("""
                INSERT INTO reviews (appid, total_reviews, positive_percentage)
                VALUES (?, ?, ?)""", appid, totalReviews, positive);
        jdbc.update("""
                INSERT INTO game_text_embeddings (appid, embedding, model, embedded_at)
                VALUES (?, CAST(? AS vector), 'bge-m3', now())""", appid, vec(head));
    }

    @BeforeEach
    void setUp() {
        insert(SEED, 100, new BigDecimal("92.00"), true, false, false, false, 1.0, 0.0);
    }

    @Test
    void returnsOnlyBand() {
        insert(880_001L, 2, new BigDecimal("90.00"), false, false, false, false, 1.0, 0.01);
        insert(880_002L, 3, new BigDecimal("90.00"), false, false, false, false, 1.0, 0.02);
        insert(880_003L, 49, new BigDecimal("90.00"), false, false, false, false, 1.0, 0.03);
        insert(880_004L, 50, new BigDecimal("90.00"), false, false, false, false, 1.0, 0.04);

        List<IndieHit> hits = repo.findIndieNearest(vec(1.0, 0.0), null, null, List.of(), 70, 30, 1500);

        assertThat(hits).extracting(IndieHit::appid).containsExactly(880_002L, 880_003L);
        assertThat(hits.get(0).totalReviews()).isEqualTo(3);
        assertThat(hits.get(0).positivePercentage()).isEqualByComparingTo("90.00");
    }

    @Test
    void skipsLowPositive() {
        insert(880_011L, 15, new BigDecimal("69.99"), false, false, false, false, 1.0, 0.01);
        insert(880_012L, 15, new BigDecimal("70.00"), false, false, false, false, 1.0, 0.02);
        insert(880_013L, 15, null, false, false, false, false, 1.0, 0.03);

        List<IndieHit> hits = repo.findIndieNearest(vec(1.0, 0.0), null, null, List.of(), 70, 30, 1500);

        assertThat(hits).extracting(IndieHit::appid).containsExactly(880_012L);
    }

    @Test
    void skipsNonGameAndStale() {
        insert(880_021L, 20, new BigDecimal("90.00"), false, false, true, false, 1.0, 0.01);
        insert(880_022L, 20, new BigDecimal("90.00"), false, false, false, true, 1.0, 0.02);
        insert(880_023L, 20, new BigDecimal("90.00"), false, false, false, false, 1.0, 0.03);

        List<IndieHit> hits = repo.findIndieNearest(vec(1.0, 0.0), null, null, List.of(), 70, 30, 1500);

        assertThat(hits).extracting(IndieHit::appid).containsExactly(880_023L);
    }

    @Test
    void appliesKoreanAndFree() {
        insert(880_031L, 20, new BigDecimal("85.00"), true, false, false, false, 1.0, 0.01);
        insert(880_032L, 20, new BigDecimal("85.00"), false, true, false, false, 1.0, 0.02);
        insert(880_033L, 20, new BigDecimal("85.00"), true, true, false, false, 1.0, 0.03);

        assertThat(repo.findIndieNearest(vec(1.0, 0.0), true, null, List.of(), 70, 30, 1500))
                .extracting(IndieHit::appid).containsExactly(880_031L, 880_033L);
        assertThat(repo.findIndieNearest(vec(1.0, 0.0), null, true, List.of(), 70, 30, 1500))
                .extracting(IndieHit::appid).containsExactly(880_032L, 880_033L);
        assertThat(repo.findIndieNearest(vec(1.0, 0.0), null, null, List.of(), 70, 30, 1500))
                .extracting(IndieHit::appid).containsExactly(880_031L, 880_032L, 880_033L);
    }

    @Test
    void skipsExcluded() {
        insert(880_041L, 20, new BigDecimal("85.00"), false, false, false, false, 1.0, 0.01);
        insert(880_042L, 20, new BigDecimal("85.00"), false, false, false, false, 1.0, 0.02);

        assertThat(repo.findIndieNearest(vec(1.0, 0.0), null, null, List.of(880_041L), 70, 30, 1500))
                .extracting(IndieHit::appid).containsExactly(880_042L);
        assertThat(repo.findIndieNearest(vec(1.0, 0.0), null, null, List.of(), 70, 30, 1500))
                .extracting(IndieHit::appid).containsExactly(880_041L, 880_042L);
    }

    @Test
    void ordersByDistance() {
        insert(880_051L, 20, new BigDecimal("85.00"), false, false, false, false, 0.5, 0.9);
        insert(880_052L, 20, new BigDecimal("85.00"), false, false, false, false, 1.0, 0.05);
        insert(880_053L, 20, new BigDecimal("85.00"), false, false, false, false, 0.9, 0.4);

        List<IndieHit> hits = repo.findIndieNearest(vec(1.0, 0.0), null, null, List.of(), 70, 30, 1500);

        assertThat(hits).extracting(IndieHit::appid).containsExactly(880_052L, 880_053L, 880_051L);
    }

    // 행이 적은 테스트 DB 에서는 계획기가 인덱스를 안 쓸 수 있어, 설정이 실제로 걸리는지 직접 확인함
    @Test
    void appliesScanSettings() {
        repo.findIndieNearest(vec(1.0, 0.0), null, null, List.of(), 70, 30, 1500);

        assertThat(jdbc.queryForObject("SELECT current_setting('hnsw.iterative_scan')", String.class))
                .isEqualTo("relaxed_order");
        assertThat(jdbc.queryForObject("SELECT current_setting('statement_timeout')", String.class))
                .isEqualTo("1500ms");
    }

    @Test
    void fillsKWhenMostRowsFilteredOut() {
        for (int i = 0; i < 120; i++) {
            insert(881_000L + i, 100, new BigDecimal("90.00"), false, false, false, false, 1.0, 0.001 * (i + 1));
        }
        for (int i = 0; i < 30; i++) {
            insert(882_000L + i, 15, new BigDecimal("85.00"), false, false, false, false, 0.8, 0.3 + 0.01 * i);
        }

        List<IndieHit> hits = repo.findIndieNearest(vec(1.0, 0.0), null, null, List.of(), 70, 30, 1500);

        assertThat(hits).hasSize(30);
        assertThat(hits).allSatisfy(h -> assertThat(h.appid()).isBetween(882_000L, 882_029L));
    }

    @Test
    void findEmbeddingText_nullWhenMissing() {
        assertThat(repo.findEmbeddingText(SEED)).isNotBlank();
        assertThat(repo.findEmbeddingText(999_999_999L)).isNull();
    }

    @Test
    void impressionSourceAllowsIndie() {
        jdbc.update("""
                INSERT INTO recommendation_impression (client_id, appid, context, rank_position, source)
                VALUES ('client-1', ?, 'SIMILAR', 7, 'INDIE')""", SEED);

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO recommendation_impression (client_id, appid, context, rank_position, source)
                VALUES ('client-1', ?, 'SIMILAR', 8, 'X')""", SEED))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
