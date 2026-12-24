package SteamGame.recommend.domain.recommendation.similar;

import SteamGame.recommend.domain.game.entity.Game;
import SteamGame.recommend.domain.game.repository.GameRepository;
import SteamGame.recommend.domain.impression.entity.ImpressionSource;
import SteamGame.recommend.domain.recommendation.dto.IndiePickDTO;
import SteamGame.recommend.infra.embedding.IndieHit;
import SteamGame.recommend.infra.embedding.TextEmbeddingRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class IndieSlotRecommenderTest {

    TextEmbeddingRepository textEmbeddingRepository = mock(TextEmbeddingRepository.class);
    GameRepository gameRepository = mock(GameRepository.class);
    RecommendProperties props = new RecommendProperties();
    IndieSlotRecommender recommender;

    @BeforeEach
    void setUp() {
        props.setIndieSlotEnabled(true);
        recommender = new IndieSlotRecommender(textEmbeddingRepository, gameRepository, props, new Random(42L));
    }

    private static Game game(long appid) {
        Game g = new Game();
        g.setAppid(appid);
        g.setName("Indie " + appid);
        g.setFree(true);
        return g;
    }

    private static IndieHit hit(long appid, int reviews, String rating) {
        return new IndieHit(appid, reviews, new BigDecimal(rating));
    }

    @Test
    void flagOff_returnsEmptyWithoutQuery() {
        props.setIndieSlotEnabled(false);

        List<IndiePickDTO> result = recommender.recommend(10L, null, null, Set.of(10L));

        assertThat(result).isEmpty();
        verifyNoInteractions(textEmbeddingRepository, gameRepository);
    }

    @Test
    void noSeedVector_returnsEmpty() {
        when(textEmbeddingRepository.findEmbeddingText(10L)).thenReturn(null);

        List<IndiePickDTO> result = recommender.recommend(10L, null, null, Set.of(10L));

        assertThat(result).isEmpty();
        verify(textEmbeddingRepository, never()).findIndieNearest(any(), any(), any(), any(), anyInt(), anyInt(), anyInt());
        verifyNoInteractions(gameRepository);
    }

    @Test
    void picksSizeFromPool() {
        when(textEmbeddingRepository.findEmbeddingText(10L)).thenReturn("[1,0]");
        List<IndieHit> pool = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            pool.add(hit(100L + i, 5 + i, String.format("8%d.50", i % 10)));
        }
        Map<Long, IndieHit> byId = pool.stream().collect(Collectors.toMap(IndieHit::appid, Function.identity()));
        when(textEmbeddingRepository.findIndieNearest(eq("[1,0]"), eq(null), eq(null), any(), eq(70), eq(30), eq(1500)))
                .thenReturn(pool);
        when(gameRepository.findByAppidIn(anyList())).thenAnswer(inv -> {
            List<Long> ids = inv.getArgument(0);
            return ids.stream().map(IndieSlotRecommenderTest::game).toList();
        });

        List<IndiePickDTO> result = recommender.recommend(10L, null, null, Set.of(10L));

        assertThat(result).hasSize(3);
        assertThat(result).extracting(p -> p.game().getAppid()).doesNotHaveDuplicates();
        assertThat(result).allSatisfy(p -> {
            IndieHit expected = byId.get(p.game().getAppid());
            assertThat(expected).isNotNull();
            assertThat(p.game().getSource()).isEqualTo(ImpressionSource.INDIE);
            assertThat(p.totalReviews()).isEqualTo(expected.totalReviews());
            assertThat(p.positiveRating()).isEqualByComparingTo(expected.positivePercentage());
        });
    }

    @Test
    void fewerThanSize_returnsAll() {
        when(textEmbeddingRepository.findEmbeddingText(10L)).thenReturn("[1,0]");
        List<IndieHit> pool = List.of(hit(201L, 12, "91.50"), hit(202L, 34, "80.00"));
        when(textEmbeddingRepository.findIndieNearest(any(), any(), any(), any(), anyInt(), anyInt(), anyInt()))
                .thenReturn(pool);
        when(gameRepository.findByAppidIn(anyList())).thenReturn(List.of(game(201L), game(202L)));

        List<IndiePickDTO> result = recommender.recommend(10L, null, null, Set.of(10L));

        assertThat(result).extracting(p -> p.game().getAppid()).containsExactlyInAnyOrder(201L, 202L);
    }

    @Test
    void passesFiltersAndExclude() {
        Set<Long> exclude = Set.of(10L, 1L, 2L, 99L);
        when(textEmbeddingRepository.findEmbeddingText(10L)).thenReturn("[1,0]");
        when(textEmbeddingRepository.findIndieNearest(any(), any(), any(), any(), anyInt(), anyInt(), anyInt()))
                .thenReturn(List.of());

        recommender.recommend(10L, true, null, exclude);

        verify(textEmbeddingRepository).findIndieNearest("[1,0]", true, null, exclude, 70, 30, 1500);
    }

    @Test
    void repositoryThrows_returnsEmpty() {
        when(textEmbeddingRepository.findEmbeddingText(10L)).thenReturn("[1,0]");
        when(textEmbeddingRepository.findIndieNearest(any(), any(), any(), any(), anyInt(), anyInt(), anyInt()))
                .thenThrow(new QueryTimeoutException("timeout"));

        assertThat(recommender.recommend(10L, null, null, Set.of(10L))).isEmpty();

        when(textEmbeddingRepository.findEmbeddingText(10L)).thenThrow(new RuntimeException("boom"));

        assertThat(recommender.recommend(10L, null, null, Set.of(10L))).isEmpty();
    }

    @Test
    void gameMissingFromLookup_isSkipped() {
        when(textEmbeddingRepository.findEmbeddingText(10L)).thenReturn("[1,0]");
        List<IndieHit> pool = List.of(hit(301L, 10, "88.00"), hit(302L, 20, "77.00"));
        when(textEmbeddingRepository.findIndieNearest(any(), any(), any(), any(), anyInt(), anyInt(), anyInt()))
                .thenReturn(pool);
        when(gameRepository.findByAppidIn(anyList())).thenReturn(List.of(game(301L)));

        List<IndiePickDTO> result = recommender.recommend(10L, null, null, Set.of(10L));

        assertThat(result).extracting(p -> p.game().getAppid()).containsExactly(301L);
    }
}
