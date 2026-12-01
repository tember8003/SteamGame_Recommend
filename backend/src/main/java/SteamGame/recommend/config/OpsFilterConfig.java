package SteamGame.recommend.config;

import SteamGame.recommend.domain.ops.OpsRepository;
import SteamGame.recommend.domain.ops.RejectIpTracker;
import SteamGame.recommend.infra.web.ClientIpResolver;
import SteamGame.recommend.infra.web.RejectStatsFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

// 거부 요청 집계 필터를 보안 필터 체인(-100)보다 앞에 등록함, CORS 거부와 요청 제한의 최종 상태를 보려면 가장 바깥이어야 함
@Configuration
public class OpsFilterConfig {

    @Bean
    public FilterRegistrationBean<RejectStatsFilter> rejectStatsFilter(OpsRepository repository, RejectIpTracker tracker,
                                                                       ClientIpResolver ipResolver) {
        FilterRegistrationBean<RejectStatsFilter> bean =
                new FilterRegistrationBean<>(new RejectStatsFilter(repository, tracker, ipResolver));
        bean.addUrlPatterns("/api/*");
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return bean;
    }
}
