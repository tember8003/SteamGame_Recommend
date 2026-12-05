package SteamGame.recommend.controller;

import org.junit.jupiter.api.Test;
import org.springframework.boot.health.actuate.endpoint.HealthDescriptor;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.actuate.endpoint.IndicatedHealthDescriptor;
import org.springframework.boot.health.contributor.Status;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PublicHealthControllerTest {

    private MockMvc mockMvcWith(Status status) {
        // HealthDescriptor 는 sealed 라 mock 이 안 된다, 허용된 하위 클래스 중 하나를 mock 한다
        HealthDescriptor descriptor = mock(IndicatedHealthDescriptor.class);
        given(descriptor.getStatus()).willReturn(status);
        HealthEndpoint healthEndpoint = mock(HealthEndpoint.class);
        given(healthEndpoint.health()).willReturn(descriptor);
        return MockMvcBuilders.standaloneSetup(new PublicHealthController(healthEndpoint)).build();
    }

    @Test
    void up_returns200_withStatusOnly() throws Exception {
        mockMvcWith(Status.UP).perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"status\":\"UP\"}", JsonCompareMode.STRICT))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void down_returns503_withStatusOnly() throws Exception {
        mockMvcWith(Status.DOWN).perform(get("/actuator/health"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().json("{\"status\":\"DOWN\"}", JsonCompareMode.STRICT));
    }
}
