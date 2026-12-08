package SteamGame.recommend.infra.llm;

import java.util.Optional;

// 텍스트 LLM 채팅 완성 제공자 추상화임, 구현체를 여러 개 두고 @Order 로 우선순위를 정함
public interface ChatCompletionProvider {

    // 사용량 기록에 쓰는 제공자 이름, AiUsageRecorder 의 상수와 같아야 함
    String id();

    boolean isEnabled();

    // 라우터가 남은 시간 안에 끝날 수 있는 제공자만 부르려고 씀
    // 기본값 0 은 타임아웃을 모른다는 뜻이라 남은 시간이 조금이라도 있으면 부름
    default long timeoutMs() {
        return 0;
    }

    Optional<String> complete(ChatRequest request);
}
