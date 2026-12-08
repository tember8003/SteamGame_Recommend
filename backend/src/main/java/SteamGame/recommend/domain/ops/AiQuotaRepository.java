package SteamGame.recommend.domain.ops;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

// 유료 AI 호출 전에 하루 몫에서 한 자리를 확보함, 확보하지 못하면 부르지 않음
@Repository
public class AiQuotaRepository {

    private final JdbcTemplate jdbc;

    public AiQuotaRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ON CONFLICT 갱신은 행 잠금 뒤 WHERE 를 다시 보므로 동시에 불려도 limit 을 넘겨 확보하지 않음
    // 상한에 닿았으면 갱신 행이 없어 RETURNING 이 비고 false 가 됨
    public boolean tryReserve(String provider, LocalDate day, int limit) {
        if (limit <= 0) {
            return false;
        }
        List<Integer> used = jdbc.queryForList("""
                INSERT INTO ai_daily_quota (day, provider, used) VALUES (?, ?, 1)
                ON CONFLICT (day, provider) DO UPDATE SET used = ai_daily_quota.used + 1
                WHERE ai_daily_quota.used < ?
                RETURNING used
                """, Integer.class, day, provider, limit);
        return !used.isEmpty();
    }
}
