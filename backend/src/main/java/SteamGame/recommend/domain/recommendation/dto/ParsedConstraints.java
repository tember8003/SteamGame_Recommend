package SteamGame.recommend.domain.recommendation.dto;

import java.util.List;

// 자연어 파싱 결과로 얻은 제약, 하드 제약과 포함과 제외 태그, 분위기 텍스트를 함께 담는다
public record ParsedConstraints(
        Integer players,
        Integer budgetUsd,
        Boolean needsCoop,
        String moodText,
        List<String> includeTags,
        List<String> excludeTags) {

    // includeTags 도입 전 5인자 생성자를 쓰는 기존 테스트와 호출부 호환을 유지한다
    public ParsedConstraints(Integer players, Integer budgetUsd, Boolean needsCoop,
                             String moodText, List<String> excludeTags) {
        this(players, budgetUsd, needsCoop, moodText, null, excludeTags);
    }
}
