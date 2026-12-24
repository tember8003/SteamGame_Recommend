package SteamGame.recommend.domain.impression.entity;

// 비슷한 게임 추천에서 그 게임을 고른 순위기
// GEMINI=설명문 임베딩, GNN=태그 구조 임베딩, TAG=태그 동시 출현 대체 경로, INDIE=덜 알려진 인디 칸(bge-m3)
public enum ImpressionSource {
    GEMINI,
    GNN,
    TAG,
    INDIE
}
