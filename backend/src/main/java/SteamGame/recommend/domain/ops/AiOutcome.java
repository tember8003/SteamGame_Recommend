package SteamGame.recommend.domain.ops;

import java.util.List;

public final class AiOutcome {

    // 실제로 요청을 보낸 결과
    public static final String OK = "ok";
    public static final String TIMEOUT = "timeout";
    public static final String RATE_LIMITED = "rate_limited";
    public static final String SERVER_ERROR = "server_error";
    public static final String CLIENT_ERROR = "client_error";
    public static final String ERROR = "error";
    // 호출했지만 모델이 형식을 맞추지 못함
    public static final String INVALID = "invalid";

    // 캐시 조회 결과, 외부 호출이 아님
    public static final String CACHE_HIT = "hit";
    public static final String CACHE_MISS = "miss";

    // 요청을 보내지 않았거나 이미 센 호출을 다시 남긴 기록
    public static final String CIRCUIT_OPEN = "circuit_open";
    public static final String UNUSABLE = "unusable";
    public static final String BUSY = "busy";
    public static final String QUOTA = "quota";
    public static final String QUOTA_ERROR = "quota_error";

    // 한도 판정과 호출 수에서 빼는 결과
    public static final List<String> NOT_A_CALL = List.of(CIRCUIT_OPEN, UNUSABLE, BUSY, QUOTA, QUOTA_ERROR);

    private AiOutcome() {
    }
}
