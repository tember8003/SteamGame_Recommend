package SteamGame.recommend.controller;

import SteamGame.recommend.domain.feedback.service.FeedbackSuppressionService;
import SteamGame.recommend.domain.game.dto.SteamIdRequestDTO;
import SteamGame.recommend.domain.game.dto.TextRequestDTO;
import SteamGame.recommend.domain.impression.service.ImpressionService;
import SteamGame.recommend.domain.recommendation.dto.RecommendationResultDTO;
import SteamGame.recommend.domain.recommendation.service.MatchService;
import SteamGame.recommend.domain.recommendation.service.RecommendService;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// 추천 요청 로그에 Steam ID 원문, 프로필 별칭, 입력 문장이 남지 않는지 본다
class RecommendControllerLogMaskingTest {

    private static final String PROFILE_URL = "https://steamcommunity.com/id/myvanity";
    private static final String SECRET_TEXT = "친구랑 할 비밀문장";

    RecommendService recommendService = mock(RecommendService.class);
    MatchService matchService = mock(MatchService.class);
    FeedbackSuppressionService suppressionService = mock(FeedbackSuppressionService.class);
    ImpressionService impressionService = mock(ImpressionService.class);
    RecommendController controller = new RecommendController(recommendService, matchService, suppressionService, impressionService);

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final Logger controllerLogger = (Logger) LoggerFactory.getLogger(RecommendController.class);

    @BeforeEach
    void attachAppender() {
        logs.start();
        controllerLogger.addAppender(logs);
    }

    @AfterEach
    void detachAppender() {
        controllerLogger.detachAppender(logs);
    }

    private RecommendationResultDTO stubResult() {
        RecommendationResultDTO result = mock(RecommendationResultDTO.class);
        when(result.getRecommendedGame()).thenReturn(List.of());
        when(result.getUsedTags()).thenReturn(List.of());
        return result;
    }

    private List<String> messages() {
        return logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    private SteamIdRequestDTO steamIdRequest() {
        SteamIdRequestDTO dto = new SteamIdRequestDTO();
        dto.setSteamId(PROFILE_URL);
        return dto;
    }

    private TextRequestDTO textRequest() {
        TextRequestDTO dto = new TextRequestDTO();
        dto.setText(SECRET_TEXT);
        return dto;
    }

    @Test
    void profile_successAndErrorLogs_hideVanity() {
        RecommendationResultDTO result = stubResult();
        when(recommendService.recommendByProfile(any(), anyInt(), any(), any(), any()))
                .thenReturn(result)
                .thenThrow(new IllegalStateException("boom"));

        controller.randomGameByProfile(steamIdRequest());
        assertThatThrownBy(() -> controller.randomGameByProfile(steamIdRequest()))
                .isInstanceOf(IllegalStateException.class);

        assertThat(messages()).hasSize(4)
                .allSatisfy(message -> assertThat(message).doesNotContain("myvanity"))
                .allSatisfy(message -> assertThat(message).contains("***nity"));
    }

    @Test
    void recentPlay_successAndErrorLogs_hideVanity() {
        RecommendationResultDTO result = stubResult();
        when(recommendService.recommendByRecentPlay(any(), anyInt(), any(), any(), any()))
                .thenReturn(result)
                .thenThrow(new IllegalStateException("boom"));

        controller.randomGameByRecentPlay(steamIdRequest());
        assertThatThrownBy(() -> controller.randomGameByRecentPlay(steamIdRequest()))
                .isInstanceOf(IllegalStateException.class);

        assertThat(messages()).hasSize(4)
                .allSatisfy(message -> assertThat(message).doesNotContain("myvanity"))
                .allSatisfy(message -> assertThat(message).contains("***nity"));
    }

    @Test
    void input_successAndErrorLogs_keepOnlyTextLength() {
        RecommendationResultDTO result = stubResult();
        when(recommendService.selectInfo(any(), anyInt(), any(), any(), any()))
                .thenReturn(result)
                .thenThrow(new IllegalStateException("boom"));

        controller.inputRandomGame(textRequest());
        assertThatThrownBy(() -> controller.inputRandomGame(textRequest()))
                .isInstanceOf(IllegalStateException.class);

        assertThat(messages()).isNotEmpty()
                .allSatisfy(message -> assertThat(message).doesNotContain("비밀문장"));
        // 요청 로그 두 번과 오류 로그 한 번에 길이만 남는다, "친구랑 할 비밀문장" 은 10글자
        assertThat(messages()).filteredOn(message -> message.contains("textLength=10")).hasSize(3);
    }
}
