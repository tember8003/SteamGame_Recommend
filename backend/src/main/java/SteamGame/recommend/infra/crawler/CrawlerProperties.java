package SteamGame.recommend.infra.crawler;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@ConfigurationProperties(prefix = "app.crawler")
public class CrawlerProperties {
    private int minReviews = 50;

    public int getMinReviews() { return minReviews; }
    public void setMinReviews(int minReviews) { this.minReviews = minReviews; }

    private long detailDelayMs = 1500;
    private int dailyDetailBatchSize = 200;
    private int reviewSampleMaxChars = 2000;

    public long getDetailDelayMs() { return detailDelayMs; }
    public void setDetailDelayMs(long detailDelayMs) { this.detailDelayMs = detailDelayMs; }
    public int getDailyDetailBatchSize() { return dailyDetailBatchSize; }
    public void setDailyDetailBatchSize(int dailyDetailBatchSize) { this.dailyDetailBatchSize = dailyDetailBatchSize; }
    public int getReviewSampleMaxChars() { return reviewSampleMaxChars; }
    public void setReviewSampleMaxChars(int reviewSampleMaxChars) { this.reviewSampleMaxChars = reviewSampleMaxChars; }

    private String steamApiBaseUrl = "https://api.steampowered.com";
    private int catalogPageSize = 1000;
    private int catalogMaxPages = 200;
    private long catalogCallDelayMs = 1000;
    private List<Long> catalogRetryBackoffMs = List.of(30000L, 60000L, 120000L);

    public String getSteamApiBaseUrl() { return steamApiBaseUrl; }
    public void setSteamApiBaseUrl(String steamApiBaseUrl) { this.steamApiBaseUrl = steamApiBaseUrl; }
    public int getCatalogPageSize() { return catalogPageSize; }
    public void setCatalogPageSize(int catalogPageSize) { this.catalogPageSize = catalogPageSize; }
    public int getCatalogMaxPages() { return catalogMaxPages; }
    public void setCatalogMaxPages(int catalogMaxPages) { this.catalogMaxPages = catalogMaxPages; }
    public long getCatalogCallDelayMs() { return catalogCallDelayMs; }
    public void setCatalogCallDelayMs(long catalogCallDelayMs) { this.catalogCallDelayMs = catalogCallDelayMs; }
    public List<Long> getCatalogRetryBackoffMs() { return catalogRetryBackoffMs; }
    public void setCatalogRetryBackoffMs(List<Long> catalogRetryBackoffMs) { this.catalogRetryBackoffMs = catalogRetryBackoffMs; }

    // Steam 응답이 하루 이틀 흔들려 빠진 게임을 바로 숨기지 않으려는 유예, 상한은 응답 이상으로 대량 누락될 때 표시를 막는 안전장치
    private int staleGraceDays = 3;
    private double staleMaxRatio = 0.2;

    public int getStaleGraceDays() { return staleGraceDays; }
    public void setStaleGraceDays(int staleGraceDays) { this.staleGraceDays = staleGraceDays; }
    public double getStaleMaxRatio() { return staleMaxRatio; }
    public void setStaleMaxRatio(double staleMaxRatio) { this.staleMaxRatio = staleMaxRatio; }
}
