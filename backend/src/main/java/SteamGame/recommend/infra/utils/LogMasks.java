package SteamGame.recommend.infra.utils;

// 로그는 Loki 에 14일 남으므로 Steam ID 와 프로필 주소는 끝 4글자만 남겨 요청을 짝지을 수만 있게 한다
public final class LogMasks {

    private static final int VISIBLE_TAIL = 4;
    private static final String MASK = "***";

    private LogMasks() {
    }

    public static String steamId(String raw) {
        if (raw == null) {
            return "null";
        }
        // 4글자 이하는 끝 4글자가 곧 원문이라 아무것도 보여 주지 않는다
        if (raw.isBlank() || raw.length() <= VISIBLE_TAIL) {
            return MASK;
        }
        return MASK + raw.substring(raw.length() - VISIBLE_TAIL);
    }
}
