package SteamGame.recommend.controller;

import SteamGame.recommend.config.RateLimitProperties;
import SteamGame.recommend.config.SecurityConfig;
import SteamGame.recommend.domain.feedback.service.FeedbackSuppressionService;
import SteamGame.recommend.domain.impression.service.ImpressionService;
import SteamGame.recommend.domain.recommendation.service.MatchService;
import SteamGame.recommend.domain.recommendation.service.RecommendService;
import SteamGame.recommend.infra.web.ClientIpResolver;
import SteamGame.recommend.infra.web.RateLimitFilter;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 형식이 틀린 Steam ID 가 서비스까지 가면 steamApi 서킷이 실패로 세어 모든 사용자의 프로필 추천이 막히므로 요청 단계에서 400 이어야 한다
@WebMvcTest(RecommendController.class)
@Import({SecurityConfig.class, RateLimitFilter.class, RateLimitProperties.class, ClientIpResolver.class})
class RecommendControllerSteamIdValidationTest {

    @Autowired MockMvc mvc;
    @MockitoBean MatchService matchService;
    @MockitoBean RecommendService recommendService;
    @MockitoBean FeedbackSuppressionService suppressionService;
    @MockitoBean ImpressionService impressionService;

    @ParameterizedTest
    @ValueSource(strings = {"/api/recommend/profile", "/api/recommend/recent-play"})
    void malformedSteamId_isRejectedBeforeService(String path) throws Exception {
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"steamId\":\"00000000000000000\",\"review\":0}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(recommendService);
    }
}
