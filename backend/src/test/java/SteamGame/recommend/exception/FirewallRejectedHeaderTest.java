package SteamGame.recommend.exception;

import SteamGame.recommend.config.RateLimitProperties;
import SteamGame.recommend.config.SecurityConfig;
import SteamGame.recommend.controller.MetricsController;
import SteamGame.recommend.domain.metrics.service.MetricsDashboardService;
import SteamGame.recommend.domain.metrics.service.MetricsExplorerService;
import SteamGame.recommend.domain.metrics.repository.GameExplorerQueries;
import SteamGame.recommend.domain.metrics.service.MetricsStatusService;
import SteamGame.recommend.infra.web.ClientIpResolver;
import SteamGame.recommend.infra.web.RateLimitFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 컨트롤러가 읽는 헤더에 제어 문자가 있으면 방화벽 거부를 400 으로 응답한다
// RateLimitMetricsStatusTest 와 설정을 똑같이 맞춰 같은 스프링 컨텍스트를 재사용한다
@WebMvcTest(MetricsController.class)
@Import({SecurityConfig.class, RateLimitFilter.class, RateLimitProperties.class, ClientIpResolver.class})
@TestPropertySource(properties = "app.metrics.token=secret")
class FirewallRejectedHeaderTest {

    @Autowired MockMvc mvc;
    @MockitoBean GameExplorerQueries games;
    @MockitoBean MetricsExplorerService explorerService;
    @MockitoBean MetricsDashboardService dashboardService;
    @MockitoBean MetricsStatusService statusService;

    @Test
    void controlCharInReadHeader_is400NotServerError() throws Exception {
        mvc.perform(get("/api/metrics/status")
                        .header("X-Metrics-Token", "secret\u0007")
                        .with(req -> { req.setRemoteAddr("10.9.0.1"); return req; }))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("REQUEST_REJECTED"));

        verifyNoInteractions(statusService);
    }
}
