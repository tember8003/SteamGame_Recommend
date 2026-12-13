package SteamGame.recommend.domain.game.service;

import SteamGame.recommend.domain.game.entity.Game;
import SteamGame.recommend.domain.game.repository.GameRepository;
import SteamGame.recommend.domain.game.repository.ReviewRepository;
import SteamGame.recommend.domain.recommendation.dto.SteamAppDTO;
import SteamGame.recommend.domain.tag.service.TagService;
import SteamGame.recommend.infra.embedding.EmbeddingProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class GameServiceDedupTest {

    @Mock GameRepository gameRepository;
    @Mock TagService tagService;
    @Mock ReviewRepository reviewRepository;
    @Spy EmbeddingProperties embeddingProperties = new EmbeddingProperties();
    @InjectMocks GameService gameService;

    private Game game(long appid) {
        Game g = new Game();
        g.setAppid(appid);
        g.setName("game-" + appid);
        return g;
    }

    private List<Game> games(long fromAppid, int count) {
        return java.util.stream.LongStream.range(fromAppid, fromAppid + count).mapToObj(this::game).toList();
    }

    @Test
    void excludeAppids_skipsRequestedApps() {
        given(gameRepository.findRandomGameByTags(any(), anyLong(), anyInt(), any(), any(), any(), any()))
                .willReturn(List.of(game(1), game(2), game(3), game(4)));

        List<SteamAppDTO> result = gameService.findNonDuplicate(
                new String[]{"RPG"}, 0, false, false, false, null, Set.of(2L, 3L));

        assertThat(result).extracting(SteamAppDTO::getAppid)
                .containsExactlyInAnyOrder(1L, 4L);
    }

    @Test
    void noGlobalSuppression_repeatedCallsCanReturnSameApp() {
        given(gameRepository.findRandomGameByTags(any(), anyLong(), anyInt(), any(), any(), any(), any()))
                .willReturn(List.of(game(1), game(2), game(3), game(4)));

        List<SteamAppDTO> first = gameService.findNonDuplicate(
                new String[]{"RPG"}, 0, false, false, false, null, Set.of());
        List<SteamAppDTO> second = gameService.findNonDuplicate(
                new String[]{"RPG"}, 0, false, false, false, null, Set.of());

        // 전역 억제가 사라져 두 호출이 같은 appid 를 반환할 수 있음
        assertThat(first).extracting(SteamAppDTO::getAppid).contains(1L);
        assertThat(second).extracting(SteamAppDTO::getAppid).contains(1L);
    }

    @Test
    void defaultResultSizeIsSix() {
        // 홈 격자가 3/2/1열이라 6개면 빈 칸 없이 맞는다
        assertThat(new EmbeddingProperties().getResultSize()).isEqualTo(6);
    }

    @Test
    void findNonDuplicate_returnsUpToResultSize() {
        given(gameRepository.findRandomGameByTags(any(), anyLong(), anyInt(), any(), any(), any(), any()))
                .willReturn(games(1, 8));

        List<SteamAppDTO> result = gameService.findNonDuplicate(
                new String[]{"RPG"}, 0, false, false, false, null, Set.of());

        assertThat(result).extracting(SteamAppDTO::getAppid).containsExactly(1L, 2L, 3L, 4L, 5L, 6L);
    }

    @Test
    void findNonDuplicate_followsConfiguredResultSize() {
        embeddingProperties.setResultSize(3);
        given(gameRepository.findRandomGameByTags(any(), anyLong(), anyInt(), any(), any(), any(), any()))
                .willReturn(games(1, 8));

        List<SteamAppDTO> result = gameService.findNonDuplicate(
                new String[]{"RPG"}, 0, false, false, false, null, Set.of());

        assertThat(result).hasSize(3);
    }

    @Test
    void findByTagOverlap_returnsAtMostResultSizeAndPassesExclusions() {
        given(gameRepository.findGamesByTagOverlap(any(), anyInt(), any(), any(), any()))
                .willReturn(games(1, 8));

        List<SteamAppDTO> result = gameService.findByTagOverlap(new String[]{"RPG"}, 0, null, null, Set.of(9L));

        assertThat(result).extracting(SteamAppDTO::getAppid).containsExactly(1L, 2L, 3L, 4L, 5L, 6L);
        verify(gameRepository).findGamesByTagOverlap(List.of("RPG"), 0, null, null, List.of(9L));
    }

    @Test
    void findByTagOverlap_sendsSentinelWhenNoExclusionsAndThrows404WhenEmpty() {
        given(gameRepository.findGamesByTagOverlap(any(), anyInt(), any(), any(), any())).willReturn(List.of());

        assertThatThrownBy(() -> gameService.findByTagOverlap(new String[]{"RPG"}, 0, null, null, null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(gameRepository).findGamesByTagOverlap(List.of("RPG"), 0, null, null, List.of(-1L));
    }

    @Test
    void findByTagOverlap_emptyTagsIs404WithoutQuery() {
        assertThatThrownBy(() -> gameService.findByTagOverlap(new String[0], 0, null, null, Set.of()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(gameRepository);
    }

    @Test
    void findByTagOverlap_dropsNullFromExclusions() {
        given(gameRepository.findGamesByTagOverlap(any(), anyInt(), any(), any(), any())).willReturn(List.of(game(1)));
        Set<Long> withNull = new HashSet<>(Arrays.asList(9L, null));

        gameService.findByTagOverlap(new String[]{"RPG"}, 0, null, null, withNull);

        // SQL 의 NOT IN 목록에 NULL 이 섞이면 모든 행이 걸러지므로 넘기기 전에 뺀다
        verify(gameRepository).findGamesByTagOverlap(List.of("RPG"), 0, null, null, List.of(9L));
    }

    @Test
    void nullExcludeAppids_isTreatedAsEmpty() {
        given(gameRepository.findRandomGameByTags(any(), anyLong(), anyInt(), any(), any(), any(), any()))
                .willReturn(List.of(game(1), game(2), game(3), game(4)));

        List<SteamAppDTO> result = gameService.findNonDuplicate(
                new String[]{"RPG"}, 0, false, false, false, null, null);

        assertThat(result).hasSize(4);
    }
}
