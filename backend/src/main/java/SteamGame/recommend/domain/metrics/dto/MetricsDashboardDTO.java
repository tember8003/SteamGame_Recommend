package SteamGame.recommend.domain.metrics.dto;

import java.util.List;

// 관리자 대시보드 응답, 영역 순서는 설계 문서 3절과 같다
public record MetricsDashboardDTO(
        String range,
        String from,
        String to,
        String timezone,
        Funnels funnels,
        List<Daily> trend,
        Distribution distribution,
        Recommendations recommendations,
        Shares shares,
        Inflow inflow) {

    // 유입 영역이 생기기 전의 응답 모양
    public MetricsDashboardDTO(String range, String from, String to, String timezone, Funnels funnels, List<Daily> trend,
                               Distribution distribution, Recommendations recommendations, Shares shares) {
        this(range, from, to, timezone, funnels, trend, distribution, recommendations, shares, null);
    }

    public record Step(String step, long visitors) {
    }

    public record Funnels(List<Step> taste, List<Step> library) {
    }

    public record Daily(String date, long visitors, long testCompletes, long libraryCompletes) {
    }

    public record CodeCount(String code, long count) {
    }

    // libraryRecordedSince 는 판정 기록이 처음 남은 날이고 없으면 null 이다
    public record Distribution(List<CodeCount> features, List<CodeCount> tasteTypes, List<CodeCount> libraryLedger,
                               List<CodeCount> libraryCrime, List<CodeCount> libraryGenre, String libraryRecordedSince) {
    }

    public record ContextMetric(String context, long impressions, long up, long down, long click, double upRate) {
    }

    public record TopGame(long appid, String name, long impressions) {
    }

    public record Recommendations(long totalImpressions, List<ContextMetric> contexts, List<TopGame> topGames) {
    }

    // 클릭이 0 이면 inflowPerClick 은 null 이다
    public record ShareStat(long linkClicks, long imageClicks, long inflows, Double inflowPerClick) {
    }

    public record Shares(ShareStat taste, ShareStat library) {
    }

    // 유입원은 기간 안에서 그 사람의 첫 방문 유입원으로 정한다, 유입원을 기록하기 전 방문은 unknown
    // selected 는 기능을 고른 사람, completed 는 취향 테스트나 라이브러리 분석을 끝낸 사람 수다
    public record SourceRow(String source, long visitors, long selected, long completed) {
    }

    public record CampaignRow(String source, String campaign, long visitors) {
    }

    public record Inflow(List<SourceRow> sources, List<CampaignRow> campaigns) {
    }
}
