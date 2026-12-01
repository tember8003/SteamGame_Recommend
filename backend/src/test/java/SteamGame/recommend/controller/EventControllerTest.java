package SteamGame.recommend.controller;

import SteamGame.recommend.config.RateLimitProperties;
import SteamGame.recommend.config.SecurityConfig;
import SteamGame.recommend.domain.event.entity.FunnelEventType;
import SteamGame.recommend.domain.event.entity.ShareChannel;
import SteamGame.recommend.domain.event.service.FunnelEventService;
import SteamGame.recommend.infra.web.ClientIpResolver;
import SteamGame.recommend.infra.web.RateLimitFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EventController.class)
@Import({SecurityConfig.class, RateLimitFilter.class, RateLimitProperties.class, ClientIpResolver.class})
class EventControllerTest {

    @Autowired MockMvc mvc;
    @MockitoBean FunnelEventService eventService;

    private void postEvent(String body, int expected) throws Exception {
        mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected));
    }

    @Test
    void validEvent_202_andRecorded() throws Exception {
        postEvent("{\"type\":\"SHARE_CLICK\",\"ref\":\"GMHS\",\"channel\":\"LINK\",\"clientId\":\"c1\"}", 202);

        verify(eventService).validate(FunnelEventType.SHARE_CLICK, "GMHS", ShareChannel.LINK);
        verify(eventService).record("c1", FunnelEventType.SHARE_CLICK, "GMHS", ShareChannel.LINK);
    }

    @Test
    void invalidCombination_400_notRecorded() throws Exception {
        doThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_EVENT"))
                .when(eventService).validate(any(), any(), any());

        postEvent("{\"type\":\"TEST_COMPLETE\"}", 400);

        verify(eventService, never()).record(any(), any(), any(), any());
    }

    @Test
    void missingType_400() throws Exception {
        postEvent("{\"ref\":\"GMHS\"}", 400);

        verify(eventService, never()).record(any(), any(), any(), any());
    }

    @Test
    void refOver32Chars_400() throws Exception {
        postEvent("{\"type\":\"SHARE_INFLOW\",\"ref\":\"" + "A".repeat(33) + "\"}", 400);

        verify(eventService, never()).record(any(), any(), any(), any());
    }

    @Test
    void clientIdWithNewline_400() throws Exception {
        postEvent("{\"type\":\"LANDING_VISIT\",\"clientId\":\"bad\nid\"}", 400);

        verify(eventService, never()).record(any(), any(), any(), any());
    }

    @Test
    void clientIdWithSpaceOrSymbol_400() throws Exception {
        postEvent("{\"type\":\"LANDING_VISIT\",\"clientId\":\"a b\"}", 400);
        postEvent("{\"type\":\"LANDING_VISIT\",\"clientId\":\"a;b\"}", 400);
    }

    @Test
    void clientIdAbsentOrAllowedChars_202() throws Exception {
        postEvent("{\"type\":\"LANDING_VISIT\"}", 202);
        postEvent("{\"type\":\"LANDING_VISIT\",\"clientId\":\"Ab_9-z\"}", 202);
    }

    // 첫 방문은 유입원과 함께 남긴다
    @Test
    void landingVisit_withInflow_recordsLanding() throws Exception {
        postEvent("{\"type\":\"LANDING_VISIT\",\"clientId\":\"c1\",\"source\":\"reddit\","
                + "\"campaign\":\"r_steam_1202\",\"landing\":\"/steam/match\"}", 202);

        verify(eventService).recordLanding("c1", "reddit", "r_steam_1202", "/steam/match");
        verify(eventService, never()).record(any(), any(), any(), any());
    }

    // 유입원은 첫 방문에만, 정해진 글자만 받는다
    @Test
    void inflowOnOtherEvent_orBadSource_400() throws Exception {
        postEvent("{\"type\":\"FEATURE_SELECT\",\"ref\":\"TASTE\",\"source\":\"reddit\"}", 400);
        postEvent("{\"type\":\"LANDING_VISIT\",\"source\":\"Reddit Post!\"}", 400);
        postEvent("{\"type\":\"LANDING_VISIT\",\"landing\":\"https://evil.example\"}", 400);

        verify(eventService, never()).recordLanding(any(), any(), any(), any());
        verify(eventService, never()).record(any(), any(), any(), any());
    }
}
