package SteamGame.recommend.domain.metrics.service;

import SteamGame.recommend.domain.metrics.DashboardRange;
import SteamGame.recommend.domain.metrics.dto.MetricsExplorerDTO;
import SteamGame.recommend.domain.metrics.repository.DashboardQueries;
import SteamGame.recommend.domain.metrics.repository.ExplorerQueries;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@Service
public class MetricsExplorerService {
    private final ExplorerQueries queries;
    private final DashboardQueries dashboard;
    private final Clock clock;

    @Autowired
    public MetricsExplorerService(ExplorerQueries queries, DashboardQueries dashboard) {
        this(queries, dashboard, Clock.systemUTC());
    }

    public MetricsExplorerService(ExplorerQueries queries, DashboardQueries dashboard, Clock clock) {
        this.queries = queries;
        this.dashboard = dashboard;
        this.clock = clock;
    }

    // 배치가 갱신되는 중에도 같은 시점의 집계를 보여 준다
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MetricsExplorerDTO explorer(DashboardRange range) {
        LocalDate first = range == DashboardRange.ALL ? dashboard.firstEventDate().orElse(null) : null;
        DashboardRange.Bounds bounds = range.bounds(clock, first);
        return new MetricsExplorerDTO(range.value(), bounds.from().toString(), bounds.to().toString(),
                range == DashboardRange.TODAY ? List.of() : queries.cohorts(bounds),
                queries.flows(bounds), queries.matrix(bounds), queries.tags(), queries.catalog(), queries.daily(bounds));
    }
}
