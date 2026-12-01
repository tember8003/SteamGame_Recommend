package SteamGame.recommend.domain.ops;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class RejectIpTrackerTest {

    // 시계를 바꿀 수 있게 한 고정 시계
    static class MovableClock extends Clock {
        final AtomicReference<Instant> now = new AtomicReference<>();
        MovableClock(Instant start) { now.set(start); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now.get(); }
    }

    @Test
    void counts_perHashedIp_andNeverExposesRawIp() {
        RejectIpTracker tracker = new RejectIpTracker(new MovableClock(Instant.parse("2026-12-02T03:00:00Z")));
        tracker.record("203.0.113.7");
        tracker.record("203.0.113.7");
        tracker.record("198.51.100.1");

        assertThat(tracker.top(5)).hasSize(2);
        assertThat(tracker.top(5).get(0).count()).isEqualTo(2);
        assertThat(tracker.top(5).get(0).ipHash()).hasSize(12).doesNotContain("203");
    }

    // 한국 날짜가 바뀌면 숫자를 버리고 소금도 새로 만든다
    @Test
    void resetsWhenKoreanDayChanges() {
        MovableClock clock = new MovableClock(Instant.parse("2026-12-02T14:59:00Z"));
        RejectIpTracker tracker = new RejectIpTracker(clock);
        tracker.record("203.0.113.7");
        String before = tracker.top(1).get(0).ipHash();

        clock.now.set(Instant.parse("2026-12-02T15:00:00Z"));
        assertThat(tracker.top(5)).isEmpty();

        tracker.record("203.0.113.7");
        assertThat(tracker.top(1).get(0).ipHash()).isNotEqualTo(before);
    }

    @Test
    void ignoresBlankIp() {
        RejectIpTracker tracker = new RejectIpTracker(new MovableClock(Instant.EPOCH));
        tracker.record(null);
        tracker.record(" ");
        assertThat(tracker.top(5)).isEmpty();
    }
}
