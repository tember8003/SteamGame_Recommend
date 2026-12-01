package SteamGame.recommend.domain.ops;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OpsHealthTest {

    // 한도를 적지 않으면 판정하지 않고, 80% 부터 경고한다
    @Test
    void quotaNear_from80PercentOnlyWhenLimitKnown() {
        assertThat(OpsHealth.quotaNear(79, 100)).isFalse();
        assertThat(OpsHealth.quotaNear(80, 100)).isTrue();
        assertThat(OpsHealth.quotaNear(1_000_000, 0)).isFalse();
        assertThat(OpsHealth.usedPercent(80, 100)).isEqualTo(80);
        assertThat(OpsHealth.usedPercent(5, 0)).isNull();
    }

    // 최근 두 칸이 직전 7일 두 칸 평균의 5배 이상이면서 최소 건수를 넘어야 급증이다
    @Test
    void spike_needsMinimumAndFiveTimesBaseline() {
        // 7일 동안 168건이면 시간당 1건, 두 칸 평균 2건, 5배는 10건
        assertThat(OpsHealth.spike(10, 168, 5)).isTrue();
        assertThat(OpsHealth.spike(9, 168, 5)).isFalse();
        // 평소가 0 이어도 최소 건수를 넘어야 울린다
        assertThat(OpsHealth.spike(29, 0, OpsHealth.AI_SPIKE_MIN)).isFalse();
        assertThat(OpsHealth.spike(30, 0, OpsHealth.AI_SPIKE_MIN)).isTrue();
        // 평소에도 많으면 최소 건수를 넘어도 급증이 아니다
        assertThat(OpsHealth.spike(100, 168 * 20, 30)).isFalse();
    }
}
