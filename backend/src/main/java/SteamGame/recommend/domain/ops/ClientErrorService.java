package SteamGame.recommend.domain.ops;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.regex.Pattern;

// 브라우저가 보낸 오류를 묶기 좋은 모양으로 다듬어 한 시간 칸에 더한다
// 경로의 식별자와 URL 쿼리를 지워 같은 오류가 한 줄로 모이게 하고, 개인정보가 섞일 여지를 줄인다
@Slf4j
@Service
public class ClientErrorService {

    static final int PAGE_MAX = 64;
    static final int MESSAGE_MAX = 200;

    private static final Pattern LOCALE_PREFIX = Pattern.compile("^/(en|ko)(?=/|$)");
    private static final Pattern NUMBER_SEGMENT = Pattern.compile("/\\d{3,}(?=/|$)");
    // 공유 ID(22자 base64url)나 긴 토큰 같은 마디
    private static final Pattern TOKEN_SEGMENT = Pattern.compile("/[A-Za-z0-9_-]{16,}(?=/|$)");
    private static final Pattern URL_QUERY = Pattern.compile("(https?://[^\\s?#]+)[?#]\\S*");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private final OpsRepository repository;
    private final Clock clock;

    @Autowired
    public ClientErrorService(OpsRepository repository) {
        this(repository, Clock.systemUTC());
    }

    ClientErrorService(OpsRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public void record(String kind, String page, String message) {
        String m = normalizeMessage(message);
        if (m.isEmpty()) {
            return;
        }
        try {
            repository.addClientError(clock.instant(), kind, normalizePage(page), m);
        } catch (RuntimeException e) {
            log.warn("프론트 오류를 저장하지 못함 kind={}", kind, e);
        }
    }

    static String normalizePage(String raw) {
        if (raw == null || raw.isBlank()) {
            return "(unknown)";
        }
        String p = raw.trim();
        int cut = indexOfAny(p, '?', '#');
        if (cut >= 0) {
            p = p.substring(0, cut);
        }
        if (!p.startsWith("/")) {
            return "(unknown)";
        }
        p = LOCALE_PREFIX.matcher(p).replaceFirst("");
        p = NUMBER_SEGMENT.matcher(p).replaceAll("/:n");
        p = TOKEN_SEGMENT.matcher(p).replaceAll("/:id");
        if (p.isEmpty()) {
            p = "/";
        }
        return p.length() <= PAGE_MAX ? p : p.substring(0, PAGE_MAX);
    }

    static String normalizeMessage(String raw) {
        if (raw == null) {
            return "";
        }
        String m = URL_QUERY.matcher(raw).replaceAll("$1");
        m = SPACES.matcher(m).replaceAll(" ").trim();
        return m.length() <= MESSAGE_MAX ? m : m.substring(0, MESSAGE_MAX);
    }

    private static int indexOfAny(String s, char a, char b) {
        int i = s.indexOf(a);
        int j = s.indexOf(b);
        if (i < 0) return j;
        if (j < 0) return i;
        return Math.min(i, j);
    }
}
