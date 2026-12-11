package SteamGame.recommend.domain.guess.service;

import SteamGame.recommend.domain.game.entity.Game;
import SteamGame.recommend.domain.game.repository.*;
import SteamGame.recommend.domain.guess.repository.ReviewQuizRepository;
import SteamGame.recommend.domain.guess.repository.ReviewQuizRepository.Candidate;
import SteamGame.recommend.domain.guess.dto.*;
import SteamGame.recommend.domain.recommendation.service.InMemoryCacheService;
import SteamGame.recommend.domain.tag.repository.TagRepository;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.time.Duration;
import java.util.*;
import java.util.stream.LongStream;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GuessServiceTest {
    @Mock GameRepository gameRepository;
    @Mock ReviewQuizRepository quizRepository;
    @Mock ReviewRepository reviewRepository;
    @Mock TagRepository tagRepository;
    @Mock InMemoryCacheService cacheService;
    @InjectMocks GuessService service;
    static Game game(long id) {
        Game g=new Game(); g.setAppid(id); g.setName("Game "+id); g.setImageUrl("image/"+id); return g;
    }
    static Candidate candidate(long id) { return new Candidate(game(id),"English positive","English negative","긍정 번역","부정 번역"); }
    void pool(int count) {
        when(quizRepository.findApprovedCandidates()).thenReturn(LongStream.rangeClosed(1,count).mapToObj(GuessServiceTest::candidate).toList());
        lenient().when(tagRepository.findTagNamesByAppIds(anyList())).thenReturn(List.of("Action"));
        lenient().when(gameRepository.findRandomGameByTags(anyList(),anyLong(),anyInt(),any(),any(),any(),anyList()))
                .thenReturn(LongStream.rangeClosed(100,140).mapToObj(GuessServiceTest::game).toList());
    }
    @Test void englishIsDefaultAndNeverLeaksMetadataOrAnswer() {
        pool(7);
        var r=service.startGame(null);
        assertThat(r.getRounds()).hasSize(7).allSatisfy(round -> {
            assertThat(round.getPositiveReview()).isEqualTo("English positive");
            assertThat(round.getNegativeReview()).isEqualTo("English negative");
            assertThat(round.isMachineTranslated()).isFalse();
            assertThat(round.getPositiveReviewOriginal()).isNull();
            assertThat(round.getNegativeReviewOriginal()).isNull();
            assertThat(round.getCorrectAnswerId()).isNull();
        });
        assertThat(JsonMapper.builder().build().writeValueAsString(r)).doesNotContain("reviewId","sha256","batchId","reviewModel","sourceUrl");
        verifyNoInteractions(reviewRepository);
        assertThat(r.getRounds()).flatExtracting(ReviewGuessRoundDTO::getGameOptions)
                .extracting(ReviewGuessGameDTO::getAppid).doesNotHaveDuplicates();
    }
    @Test void koreanUsesTranslationsAndOriginals() {
        pool(7);
        assertThat(service.startGame("ko").getRounds()).allSatisfy(r -> {
            assertThat(r.isMachineTranslated()).isTrue();
            assertThat(r.getPositiveReview()).isEqualTo("긍정 번역");
            assertThat(r.getNegativeReview()).isEqualTo("부정 번역");
            assertThat(r.getPositiveReviewOriginal()).isEqualTo("English positive");
            assertThat(r.getNegativeReviewOriginal()).isEqualTo("English negative");
        });
    }
    @Test void unknownLanguageUsesEnglish() {
        pool(7);
        assertThat(service.startGame("fr").getRounds()).allSatisfy(r -> assertThat(r.isMachineTranslated()).isFalse());
    }
    @Test void noTagsKeepsRandomDistractorSelection() {
        pool(7);
        when(tagRepository.findTagNamesByAppIds(anyList())).thenReturn(List.of());
        when(gameRepository.findRandomGamesWithoutTags(anyInt(),any(),any()))
                .thenReturn(LongStream.rangeClosed(100,140).mapToObj(GuessServiceTest::game).toList());
        assertThat(service.startGame("en").getRounds()).hasSize(7);
    }
    @Test void insufficientPoolReturns503WithoutReviewsFallback() {
        pool(6);
        assertThatThrownBy(() -> service.startGame("en")).isInstanceOfSatisfying(ResponseStatusException.class,e -> {
            assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(e.getReason()).isEqualTo("REVIEW_GUESS_POOL_NOT_READY");
        });
        verifyNoInteractions(reviewRepository,cacheService);
    }
    @Test void emptyPoolReturns503() {
        pool(0);
        assertThatThrownBy(() -> service.startGame("en")).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }
    @Test void distractorsExcludeBlankNameImageCorrectAndDuplicates() {
        pool(7);
        Game blankName=game(90); blankName.setName(" ");
        Game blankImage=game(91); blankImage.setImageUrl(" ");
        List<Game> options=new ArrayList<>(List.of(blankName,blankImage,game(1),game(100),game(100)));
        options.addAll(LongStream.rangeClosed(101,140).mapToObj(GuessServiceTest::game).toList());
        when(gameRepository.findRandomGameByTags(anyList(),anyLong(),anyInt(),any(),any(),any(),anyList())).thenReturn(options);
        assertThat(service.startGame("en").getRounds()).flatExtracting(ReviewGuessRoundDTO::getGameOptions).allSatisfy(g -> {
            assertThat(g.getName()).isNotBlank(); assertThat(g.getImageUrl()).isNotBlank();
        }).extracting(ReviewGuessGameDTO::getAppid).doesNotHaveDuplicates();
    }
    @Test void skipsCandidateWhoseSimilarPoolIsTooSmall() {
        pool(8);
        when(tagRepository.findTagNamesByAppIds(anyList())).thenAnswer(inv ->
                inv.<List<Long>>getArgument(0).getFirst()==1L ? List.of("Rare") : List.of("Action"));
        when(gameRepository.findRandomGameByTags(anyList(),anyLong(),anyInt(),any(),any(),any(),anyList()))
                .thenAnswer(inv -> inv.<List<String>>getArgument(0).contains("Rare") ? List.of()
                        : LongStream.rangeClosed(100,140).mapToObj(GuessServiceTest::game).toList());
        assertThat(service.startGame("en").getRounds()).hasSize(7)
                .flatExtracting(ReviewGuessRoundDTO::getGameOptions).extracting(ReviewGuessGameDTO::getAppid).doesNotContain(1L);
    }
    @Test void preservesSevenCorrectCandidatesWhenOtherDistractorsExist() {
        pool(7);
        List<Game> options=new ArrayList<>(LongStream.rangeClosed(1,7).mapToObj(GuessServiceTest::game).toList());
        options.addAll(LongStream.rangeClosed(100,140).mapToObj(GuessServiceTest::game).toList());
        when(gameRepository.findRandomGameByTags(anyList(),anyLong(),anyInt(),any(),any(),any(),anyList())).thenReturn(options);
        assertThat(service.startGame("en").getRounds()).hasSize(7);
    }
    @Test void sessionKeepsScoringSequenceResultsAndTtl() {
        pool(7);
        Map<String,Object> sessions=new HashMap<>();
        doAnswer(inv -> { sessions.put(inv.getArgument(0),inv.getArgument(1)); return null; })
                .when(cacheService).setObject(anyString(),any(),eq(Duration.ofHours(2)));
        when(cacheService.getObject(anyString(),eq(ReviewGuessSession.class)))
                .thenAnswer(inv -> Optional.ofNullable((ReviewGuessSession)sessions.get(inv.getArgument(0))));
        var start=service.startGame("en");
        var session=(ReviewGuessSession)sessions.get("review_guess:"+start.getSessionId());
        Long first=session.getRounds().getFirst().getCorrectAnswerId();
        assertThat(service.submitAnswer(start.getSessionId(),0,first).getCurrentScore()).isEqualTo(1);
        assertThatThrownBy(() -> service.submitAnswer(start.getSessionId(),0,first)).isInstanceOf(ResponseStatusException.class);
        for(int i=1;i<7;i++) service.submitAnswer(start.getSessionId(),i,session.getRounds().get(i).getCorrectAnswerId());
        assertThat(service.getGameResult(start.getSessionId()).getCorrectAnswers()).isEqualTo(7);
        assertThat(service.getGameStatus(start.getSessionId()).isCompleted()).isTrue();
    }
}
