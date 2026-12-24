package SteamGame.recommend.domain.metrics.dto;

import java.util.List;

// 관리자 운영 상태 응답, 기간과 무관한 지금 상태만 담는다
// ops 는 운영 지표(신호등, AI 사용량, 거부 요청, 프론트 오류)다, 운영 지표 서비스 없이 만든 응답에서는 null
public record MetricsStatusDTO(Server server, List<Event> recentEvents, Errors errors, Collection collection, Ops ops) {

    public MetricsStatusDTO(Server server, List<Event> recentEvents, Errors errors, Collection collection) {
        this(server, recentEvents, errors, collection, null);
    }

    // flywayVersion은 버전 있는 성공 기록이 없으면 null로 둔다
    public record Server(String revision, String startedAt, String flywayVersion) {
    }

    // ledgerCode, crimeCode, genreCode는 LIBRARY_COMPLETE가 아니면 비어 있다, client_id는 담지 않는다
    public record Event(String at, String type, String ref, String channel, String ledgerCode, String crimeCode, String genreCode) {
    }

    public record CodeCount(int status, String errorCode, long count) {
    }

    public record ErrorEntry(String at, int status, String errorCode, String route) {
    }

    // since에는 기동 시각을 그대로 씀
    public record Errors(String since, List<CodeCount> counts, List<ErrorEntry> recent) {
    }

    // 배치 작업마다 작업이 스스로 남긴 기록(jobs)과 실제 DB에 들어온 양(data)을 나란히 둔다, 작업의 자기 보고만 믿지 않기 위함
    public record Collection(List<Job> jobs, Data data, List<Flag> flags, List<Warning> warnings) {
    }

    // last* 는 시작 시각이 가장 늦은 기록이다, 기록이 없으면 칸은 null 로, 횟수는 0 으로 둔다
    // lastNote 는 아는 집계 값만 남긴 것이다, 예외 메시지 원문은 싣지 않음
    // stuck 은 끝나지 않은 채 24시간을 넘긴 실행이다, 이때 running 은 false 로 둔다
    // lastRunFailed 는 마지막으로 끝난 실행 기준이라 실행 중이어도 직전 실패가 보인다
    // expectedIntervalHours 가 null 이면 정기 실행이 없는 작업이라 주기 초과로 보지 않음
    public record Job(String batchType, String lastStartedAt, String lastFinishedAt, Integer lastProcessed,
                      Integer lastFailed, String lastNote, boolean lastRunFailed, boolean running, boolean stuck,
                      String lastSuccessAt, Integer lastSuccessProcessed, Integer expectedIntervalHours,
                      boolean stale, int runs7d, int failedRuns7d) {
    }

    // tagVectorMissing 은 태그가 하나라도 있는데 GNN 벡터가 없는 게임 수다, 태그 없는 게임은 학습 대상이 아님
    // textVectorMissing 은 비게임이 아니고 리뷰 3개 이상인데 설명문 벡터(game_text_embeddings)가 없는 게임 수다
    public record Data(long games, long embeddingMissing, long tagVectorMissing, long textVectorMissing,
                       long reviewTextWrites24h, String lastFunnelEventAt, String lastImpressionAt) {
        public Data(long games, long embeddingMissing, long tagVectorMissing, long reviewTextWrites24h,
                    String lastFunnelEventAt, String lastImpressionAt) {
            this(games, embeddingMissing, tagVectorMissing, 0L, reviewTextWrites24h, lastFunnelEventAt, lastImpressionAt);
        }
    }

    public record Flag(String name, boolean enabled) {
    }

    // batchType 은 특정 작업에 묶이지 않는 경고면 null 이다, 운영 경고는 대상(제공자 이름, ai, requests, frontend)을 담는다
    public record Warning(String code, String batchType) {
    }

    public record Ops(Overview overview, Ai ai, Rejects rejects, ClientErrors clientErrors) {
    }

    // 오늘과 어제(한국 날짜) 숫자를 나란히 둔다, 방문과 완료는 사람 수, blocked 는 403 과 429 를 더한 수
    // inflowYesterday 는 어제 유입원별 방문자 수로 디스코드 일일 요약에 쓴다
    public record Overview(long visitorsToday, long visitorsYesterday, long completersToday, long completersYesterday,
                           long aiCallsToday, long aiCallsYesterday, long blockedToday, long blockedYesterday,
                           long clientErrorsToday, long clientErrorsYesterday, List<SourceCount> inflowYesterday) {
    }

    public record SourceCount(String source, long visitors) {
    }

    // callsToday 는 태평양 날짜 기준이다, 한도를 적지 않으면 dailyLimit 과 usedPercent 가 null
    public record AiProvider(String provider, long callsToday, Integer dailyLimit, Integer usedPercent) {
    }

    // units 는 채팅이면 토큰, 임베딩이면 보낸 글 수, today 는 한국 날짜 기준이다
    public record AiRow(String provider, String purpose, String outcome, long calls, long units) {
    }

    public record Circuit(String name, String state) {
    }

    public record Ai(List<AiProvider> providers, List<AiRow> today, List<AiRow> week, List<Circuit> circuits) {
    }

    public record RejectRow(String route, int status, long today, long week) {
    }

    // ipHash 는 날마다 바뀌는 소금을 친 해시 앞부분이다, IP 원문은 어디에도 남기지 않는다
    public record IpCount(String ipHash, long count) {
    }

    public record Rejects(List<RejectRow> routes, List<IpCount> topIps) {
    }

    // recent 는 지금 칸과 바로 앞 칸(최대 2시간)의 합, rows 는 7일 동안 많이 난 순
    public record ClientErrorRow(String kind, String page, String message, long count, String lastHour) {
    }

    public record ClientErrors(long recent, List<ClientErrorRow> rows) {
    }
}
