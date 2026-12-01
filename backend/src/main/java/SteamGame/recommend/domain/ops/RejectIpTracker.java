package SteamGame.recommend.domain.ops;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

// 차단된 요청(403, 429)을 IP 별로 세되 IP 원문은 남기지 않는다
// 날마다 새로 만든 소금을 섞은 해시만 메모리에 두고, 날이 바뀌면 소금과 숫자를 함께 버린다
// 같은 날 같은 사람인지는 알 수 있지만 누구인지는 되돌릴 수 없다, DB 에도 쓰지 않아 배포하면 사라진다
@Component
public class RejectIpTracker {

    public record IpCount(String ipHash, long count) {
    }

    static final int MAX_ENTRIES = 10_000;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Clock clock;
    private volatile Window window;

    // 하루치 소금과 숫자를 한 묶음으로 바꿔, 날이 바뀌는 순간에도 소금과 숫자가 섞이지 않게 함
    private record Window(LocalDate day, byte[] salt, Map<String, LongAdder> counts) {
    }

    @Autowired
    public RejectIpTracker() {
        this(Clock.systemUTC());
    }

    RejectIpTracker(Clock clock) {
        this.clock = clock;
        this.window = newWindow(today());
    }

    public void record(String ip) {
        if (ip == null || ip.isBlank()) {
            return;
        }
        Window w = current();
        String key = hash(w.salt(), ip);
        // 상한에 닿으면 새 IP 는 세지 않는다, 이미 있는 IP 는 계속 센다
        if (w.counts().size() >= MAX_ENTRIES && !w.counts().containsKey(key)) {
            return;
        }
        w.counts().computeIfAbsent(key, k -> new LongAdder()).increment();
    }

    public List<IpCount> top(int n) {
        return current().counts().entrySet().stream()
                .map(e -> new IpCount(e.getKey(), e.getValue().sum()))
                .sorted(Comparator.comparingLong(IpCount::count).reversed().thenComparing(IpCount::ipHash))
                .limit(n)
                .toList();
    }

    private Window current() {
        LocalDate today = today();
        Window w = window;
        if (!w.day().equals(today)) {
            synchronized (this) {
                if (!window.day().equals(today)) {
                    window = newWindow(today);
                }
                w = window;
            }
        }
        return w;
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), KST);
    }

    private static Window newWindow(LocalDate day) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        return new Window(day, salt, new ConcurrentHashMap<>());
    }

    // 화면에서 구분할 만큼만 앞 12자리를 쓴다
    private static String hash(byte[] salt, String ip) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt);
            md.update(ip.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest()).substring(0, 12);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
