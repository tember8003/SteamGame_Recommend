package SteamGame.recommend.infra.web;

import SteamGame.recommend.domain.ops.OpsRepository;
import SteamGame.recommend.domain.ops.RejectIpTracker;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.time.Clock;
import java.util.Set;

// API 가 거부한 요청을 경로와 상태별로 센다, 남용과 보안 화면의 출처다
// 보안 필터 체인(CORS 거부 403)과 요청 제한 필터(429)보다 바깥에 두어야 최종 상태를 볼 수 있어 가장 먼저 돈다
// @Component 로 두면 @WebMvcTest 슬라이스가 필터를 자동으로 올려 DB 저장소까지 요구하므로 OpsFilterConfig 에서 등록함
@Slf4j
public class RejectStatsFilter extends OncePerRequestFilter {

    // 404 는 봇이 경로를 훑는 것이 대부분이라 뺀다, 이미 오류 코드별 횟수에 따로 잡힌다
    static final Set<Integer> TRACKED = Set.of(400, 401, 403, 413, 429);
    private static final UrlPathHelper PATH_HELPER = new UrlPathHelper();

    private final OpsRepository repository;
    private final RejectIpTracker ipTracker;
    private final ClientIpResolver ipResolver;
    private final Clock clock = Clock.systemUTC();

    public RejectStatsFilter(OpsRepository repository, RejectIpTracker ipTracker, ClientIpResolver ipResolver) {
        this.repository = repository;
        this.ipTracker = ipTracker;
        this.ipResolver = ipResolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        chain.doFilter(request, response);

        int status = response.getStatus();
        String path = PATH_HELPER.getLookupPathForRequest(request);
        if (!TRACKED.contains(status) || !path.startsWith("/api/")) {
            return;
        }
        try {
            repository.addReject(clock.instant(), routeOf(path), status);
            if (status == 403 || status == 429) {
                ipTracker.record(ipResolver.resolve(request));
            }
        } catch (RuntimeException e) {
            log.debug("거부 요청을 기록하지 못함 status={} path={}", status, path, e);
        }
    }

    // /api 아래 세 마디까지만 남겨 유형 코드나 appid 가 들어간 경로가 한 줄로 모이게 함
    static String routeOf(String path) {
        String[] parts = path.split("/");
        StringBuilder sb = new StringBuilder();
        int kept = 0;
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            sb.append('/').append(part);
            if (++kept == 3) {
                break;
            }
        }
        String route = sb.toString();
        return route.length() <= 64 ? route : route.substring(0, 64);
    }
}
