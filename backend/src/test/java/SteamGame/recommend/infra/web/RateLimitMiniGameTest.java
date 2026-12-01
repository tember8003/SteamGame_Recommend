package SteamGame.recommend.infra.web;

import SteamGame.recommend.config.RateLimitProperties;
import SteamGame.recommend.config.SecurityConfig;
import SteamGame.recommend.controller.ChoiceController;
import SteamGame.recommend.controller.GuessController;
import SteamGame.recommend.domain.choice.service.GameChoiceService;
import SteamGame.recommend.domain.guess.service.GuessService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 미니 게임 시작은 세션을 메모리에 담으므로 IP 당 1분에 10번으로 막는다, 테스트마다 다른 IP 를 써서 버킷이 섞이지 않게 함
// 서비스는 목이라 앞의 10번은 500 일 수 있다, 여기서는 제한에 걸리는지(429)만 본다
@WebMvcTest({ChoiceController.class, GuessController.class})
@Import({SecurityConfig.class, RateLimitFilter.class, RateLimitProperties.class, ClientIpResolver.class})
class RateLimitMiniGameTest {

    @Autowired MockMvc mvc;
    @MockitoBean GameChoiceService choiceService;
    @MockitoBean GuessService guessService;

    private MockHttpServletRequestBuilder startFrom(String path, String ip) {
        return post(path)
                .with(req -> { req.setRemoteAddr(ip); return req; })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}");
    }

    private void assertEleventhIsLimited(String path, String ip) throws Exception {
        for (int i = 0; i < 10; i++) {
            mvc.perform(startFrom(path, ip))
                    .andExpect(result -> assertThat(result.getResponse().getStatus()).isNotEqualTo(429));
        }
        mvc.perform(startFrom(path, ip)).andExpect(status().isTooManyRequests());
    }

    @Test
    void choiceStart_over10PerMinute_returns429() throws Exception {
        assertEleventhIsLimited("/api/choice/start", "10.9.0.1");
    }

    @Test
    void reviewGuessStart_over10PerMinute_returns429() throws Exception {
        assertEleventhIsLimited("/api/review-guess/start", "10.9.0.2");
    }
}
