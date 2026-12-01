package SteamGame.recommend.infra.web;

import SteamGame.recommend.domain.ops.OpsRepository;
import SteamGame.recommend.domain.ops.RejectIpTracker;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RejectStatsFilterTest {

    final OpsRepository repo = mock(OpsRepository.class);
    final RejectIpTracker tracker = mock(RejectIpTracker.class);
    final ClientIpResolver ips = mock(ClientIpResolver.class);
    final RejectStatsFilter filter = new RejectStatsFilter(repo, tracker, ips);

    @Test
    void routeOf_keepsThreeSegments() {
        assertThat(RejectStatsFilter.routeOf("/api/taste/types/GMHS")).isEqualTo("/api/taste/types");
        assertThat(RejectStatsFilter.routeOf("/api/events")).isEqualTo("/api/events");
        assertThat(RejectStatsFilter.routeOf("//api//recommend/match/")).isEqualTo("/api/recommend/match");
    }

    private void run(String path, int status) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", path);
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest request, jakarta.servlet.ServletResponse response) {
                ((MockHttpServletResponse) response).setStatus(status);
            }
        });
    }

    // 429 와 403 은 경로별로 세고 IP 해시도 남긴다
    @Test
    void blocked_isCountedWithIp() throws Exception {
        when(ips.resolve(any())).thenReturn("203.0.113.7");
        run("/api/recommend/input", 429);

        verify(repo).addReject(any(), eq("/api/recommend/input"), eq(429));
        verify(tracker).record("203.0.113.7");
    }

    // 400 은 세지만 IP 는 남기지 않고, 200 과 404 는 세지 않는다
    @Test
    void badRequestCountedWithoutIp_andOthersIgnored() throws Exception {
        run("/api/recommend/match", 400);
        run("/api/recommend/match", 200);
        run("/api/nope", 404);

        verify(repo, times(1)).addReject(any(), anyString(), anyInt());
        verify(tracker, never()).record(any());
    }

    @Test
    void recordingFailure_doesNotBreakResponse() throws Exception {
        doThrow(new RuntimeException("db")).when(repo).addReject(any(), anyString(), anyInt());
        run("/api/events", 400);
    }
}
