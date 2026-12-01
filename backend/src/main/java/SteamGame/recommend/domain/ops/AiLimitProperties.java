package SteamGame.recommend.domain.ops;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

// AI 제공자별 일일 호출 한도, app.ai.daily-limit.<제공자> 를 바인딩한다
// 키는 AiUsageRecorder 의 제공자 이름(groq, gemini, gemini-embed), 0 이하는 한도를 모른다는 뜻이다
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
