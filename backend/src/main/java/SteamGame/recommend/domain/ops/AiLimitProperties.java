package SteamGame.recommend.domain.ops;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

// AI 제공자별 일일 호출 한도, app.ai.daily-limit.<제공자> 를 바인딩한다
// 무료 제공자는 경고에만 쓰고, 유료인 claude 는 실제 호출 상한이라 0 이하면 부르지 않는다
@Component
@ConfigurationProperties(prefix = "app.ai")
public class AiLimitProperties {

    private Map<String, Integer> dailyLimit = new HashMap<>();

    public Map<String, Integer> getDailyLimit() { return dailyLimit; }
    public void setDailyLimit(Map<String, Integer> dailyLimit) { this.dailyLimit = dailyLimit; }

    public int limitOf(String provider) {
        Integer v = dailyLimit.get(provider);
        return v == null ? 0 : v;
    }
}
