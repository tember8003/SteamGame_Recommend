package SteamGame.recommend.domain.recommendation.similar;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.recommend")
public class RecommendProperties {

    // 비슷한 게임 추천에 태그 구조 벡터(GNN) 결과를 섞을지, 학습 배치로 벡터를 채운 뒤에 켠다
    // 꺼져 있으면 설명문 임베딩만 써서 지금과 같게 동작한다
    private boolean similarInterleaveEnabled = false;

    // 비슷한 게임 추천 아래에 덜 알려진 인디 칸(bge-m3)을 붙일지, 전체 벡터 적재 뒤 켠다
    private boolean indieSlotEnabled = false;
    private int indiePoolK = 30;
    private int indieSize = 3;
    private int indieMinPositive = 70;
    private int indieTimeoutMs = 1500;

    public boolean isSimilarInterleaveEnabled() { return similarInterleaveEnabled; }
    public void setSimilarInterleaveEnabled(boolean similarInterleaveEnabled) {
        this.similarInterleaveEnabled = similarInterleaveEnabled;
    }

    public boolean isIndieSlotEnabled() { return indieSlotEnabled; }
    public void setIndieSlotEnabled(boolean indieSlotEnabled) { this.indieSlotEnabled = indieSlotEnabled; }

    public int getIndiePoolK() { return indiePoolK; }
    public void setIndiePoolK(int indiePoolK) { this.indiePoolK = indiePoolK; }

    public int getIndieSize() { return indieSize; }
    public void setIndieSize(int indieSize) { this.indieSize = indieSize; }

    public int getIndieMinPositive() { return indieMinPositive; }
    public void setIndieMinPositive(int indieMinPositive) { this.indieMinPositive = indieMinPositive; }

    public int getIndieTimeoutMs() { return indieTimeoutMs; }
    public void setIndieTimeoutMs(int indieTimeoutMs) { this.indieTimeoutMs = indieTimeoutMs; }
}
