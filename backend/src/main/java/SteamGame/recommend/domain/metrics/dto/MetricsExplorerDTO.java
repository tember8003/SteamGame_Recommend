package SteamGame.recommend.domain.metrics.dto;

import java.util.List;

public record MetricsExplorerDTO(String range, String from, String to, List<Cohort> cohorts,
                                 List<Flow> flows, List<Reaction> matrix, List<TagPair> tags, Catalog catalog,
                                 List<Daily> daily) {
    public record Daily(String date, long visitors, long completers, long impressions, long aiCalls,
                        long blocked, long clientErrors) {}


    // 관찰일이 끝나지 않은 재방문 수는 0과 구분하려고 null로 둔다
    public record Cohort(String date, long visitors, Long d1, Long d3, Long d7) {}

    public record Flow(String source, String feature, String outcome, long visitors) {}

    public record Reaction(String context, String source, long impressions, long likes, long clicks) {}

    public record TagPair(String tag1, String tag2, long sharedGames, long games1, long games2) {}

    // Gemini는 메인 풀, GNN은 태그가 있는 메인 풀, bge-m3는 두 풀 전체가 분모다
    public record Catalog(long mainGames, long indieGames, long geminiCovered, long gnnEligible,
                          long gnnCovered, long bgeM3Covered) {}
}
