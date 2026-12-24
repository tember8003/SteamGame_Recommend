package SteamGame.recommend.domain.recommendation.service;

import SteamGame.recommend.domain.game.repository.GameRepository;
import SteamGame.recommend.domain.game.service.GameService;
import SteamGame.recommend.domain.recommendation.dto.RecommendationResultDTO;
import SteamGame.recommend.domain.recommendation.dto.SteamAppDTO;
import SteamGame.recommend.domain.recommendation.similar.IndieSlotRecommender;
import SteamGame.recommend.domain.recommendation.similar.RecommendProperties;
import SteamGame.recommend.domain.recommendation.similar.SimilarInterleaveRecommender;
import SteamGame.recommend.domain.tag.repository.TagRepository;
import SteamGame.recommend.domain.tag.service.TagService;
import SteamGame.recommend.infra.api.GeminiApiService;
import SteamGame.recommend.infra.api.GeminiEmbeddingService;
import SteamGame.recommend.infra.api.SteamApiService;
import SteamGame.recommend.infra.embedding.EmbeddingProperties;
import SteamGame.recommend.infra.embedding.EmbeddingRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RecommendServiceImplInputTest {

    GeminiApiService geminiApiService = mock(GeminiApiService.class);
    GeminiEmbeddingService embeddingService = mock(GeminiEmbeddingService.class);
    CacheService cacheService = mock(CacheService.class);
    GameService gameService = mock(GameService.class);

    RecommendServiceImpl service = new RecommendServiceImpl(
            mock(SteamApiService.class), geminiApiService, mock(TagService.class), mock(TagRepository.class),
            cacheService, gameService, mock(GameRepository.class), mock(CooccurrenceService.class),
            embeddingService, mock(EmbeddingRepository.class), new EmbeddingProperties(),
            new RecommendProperties(), mock(SimilarInterleaveRecommender.class), mock(IndieSlotRecommender.class));

    private static SteamAppDTO app(long appid) {
        SteamAppDTO dto = new SteamAppDTO();
        dto.setAppid(appid);
        return dto;
    }

    @BeforeEach
    void embeddingUnavailable() {
        // 임베딩이 실패하면 태그 검색이 유일한 경로가 된다
        when(embeddingService.embed(anyString())).thenReturn(null);
        when(gameService.findByTagOverlap(any(), anyInt(), any(), any(), any())).thenReturn(List.of(app(1), app(2)));
        when(gameService.ResponseList(any())).thenReturn(List.of());
    }

    @Test
    void embeddingFailure_usesTagOverlapNotAllTags() {
        List<String> tags = List.of("Co-op", "Survival", "Cute", "Open World", "Crafting", "Building", "Exploration", "Pixel Graphics");
        when(geminiApiService.getGeminiTags(anyString())).thenReturn(tags);

        RecommendationResultDTO result = service.selectInfo("친구랑 협동 생존 게임", 0, null, null, Set.of());

        assertThat(result.getRecommendedGame()).extracting(SteamAppDTO::getAppid).containsExactly(1L, 2L);
        verify(gameService).findByTagOverlap(tags.toArray(new String[0]), 0, null, null, Set.of());
        verify(gameService, never()).findNonDuplicate(any(), anyInt(), any(), any(), anyBoolean(), any(), any());
        // 추출에 성공한 태그는 캐시해서 같은 문장에 AI 를 다시 부르지 않는다
        verify(cacheService).cacheTags(anyString(), eq(tags));
    }

    @Test
    void fewVectorResults_areToppedUpByTagOverlapExcludingPicked() {
        List<String> tags = List.of("Co-op", "Survival");
        when(geminiApiService.getGeminiTags(anyString())).thenReturn(tags);
        when(embeddingService.embed(anyString())).thenReturn(new float[768]);
        when(gameService.findNearestSampled(any(), anyInt(), any(), any(), anyBoolean(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new ArrayList<>(List.of(app(10), app(11))));
        when(gameService.findByTagOverlap(any(), anyInt(), any(), any(), any())).thenReturn(List.of(app(12), app(13)));

        RecommendationResultDTO result = service.selectInfo("친구랑 협동 생존 게임", 0, null, null, Set.of(99L));

        assertThat(result.getRecommendedGame()).extracting(SteamAppDTO::getAppid).containsExactly(10L, 11L, 12L, 13L);
        verify(gameService).findByTagOverlap(tags.toArray(new String[0]), 0, null, null, Set.of(10L, 11L, 99L));
        verify(gameService, never()).findNonDuplicate(any(), anyInt(), any(), any(), anyBoolean(), any(), any());
    }

    @Test
    void tagExtractionFailure_doesNotCacheFallbackTags() {
        when(geminiApiService.getGeminiTags(anyString())).thenReturn(List.of());

        RecommendationResultDTO result = service.selectInfo("친구랑 협동 생존 게임", 0, null, null, Set.of());

        assertThat(result.getUsedTags()).containsExactly("Singleplayer", "Multiplayer");
        verify(cacheService, never()).cacheTags(anyString(), any());
    }
}
