package SteamGame.recommend.domain.ops;

// 운영 경고 판정 규칙, SQL 과 떼어 숫자만으로 시험할 수 있게 한다
// 급증은 "최근 칸"(지금 시간 칸과 바로 앞 칸, 최대 2시간)을 직전 7일의 같은 길이 평균과 견준다
public final class OpsHealth {

    public static final String AI_QUOTA_NEAR = "AI_QUOTA_NEAR";
    public static final String AI_SPIKE = "AI_SPIKE";
    public static final String ABUSE_SPIKE = "ABUSE_SPIKE";
    public static final String FRONTEND_ERRORS = "FRONTEND_ERRORS";

    // 최근 칸 두 개를 직전 7일(168시간) 평균 두 칸과 견줘 이 배수 이상이면 급증이다
    static final int SPIKE_FACTOR = 5;
    static final int RECENT_HOURS = 2;
    static final int BASELINE_HOURS = 168;

    // 평소가 0 에 가까울 때 몇 건만으로 울리지 않게 둔 최소 건수
    public static final long AI_SPIKE_MIN = 30;
    public static final long ABUSE_SPIKE_MIN = 50;
    public static final long FRONTEND_ERRORS_MIN = 20;

    static final int QUOTA_WARN_PERCENT = 80;

    private OpsHealth() {
    }

    // 한도를 적지 않았으면(0 이하) 판정하지 않는다
    public static boolean quotaNear(long callsToday, int dailyLimit) {
        return dailyLimit > 0 && callsToday * 100 >= (long) dailyLimit * QUOTA_WARN_PERCENT;
    }

    // 한도 대비 사용률, 한도를 모르면 null
    public static Integer usedPercent(long callsToday, int dailyLimit) {
        if (dailyLimit <= 0) {
            return null;
        }
        return (int) Math.min(999, callsToday * 100 / dailyLimit);
    }

    // recent 는 최근 두 칸 합, baseline 은 직전 168칸 합, 곱셈으로 비교해 나눗셈 반올림을 피한다
    public static boolean spike(long recent, long baseline, long minimum) {
        if (recent < minimum) {
            return false;
        }
        return recent * BASELINE_HOURS >= (long) SPIKE_FACTOR * RECENT_HOURS * baseline;
    }
}
