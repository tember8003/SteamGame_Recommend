package SteamGame.recommend.infra.llm;

import SteamGame.recommend.domain.ops.AiUsageRecorder;
import SteamGame.recommend.domain.ops.AiOutcome;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.LongSupplier;

// 활성 제공자를 @Order 순서대로 시도해 호출하는 쪽의 검증을 통과한 첫 결과를 돌려줌, 다 실패하면 empty 를 줌
@Component
public class ChatCompletionRouter {

    private final List<ChatCompletionProvider> providers;
    private final AiUsageRecorder usage;
    private final long budgetNanos;
    private final LongSupplier nanoTime;

    @Autowired
    public ChatCompletionRouter(List<ChatCompletionProvider> providers, AiUsageRecorder usage,
                                @Value("${app.llm.total-budget-ms:12000}") long totalBudgetMs) {
        this(providers, usage, totalBudgetMs, System::nanoTime);
    }

    ChatCompletionRouter(List<ChatCompletionProvider> providers, AiUsageRecorder usage,
                         long totalBudgetMs, LongSupplier nanoTime) {
        this.providers = providers;
        this.usage = usage;
        this.budgetNanos = totalBudgetMs * 1_000_000L;
        this.nanoTime = nanoTime;
    }

    public <T> Optional<T> complete(ChatRequest request, Function<String, Optional<T>> parse) {
        long start = nanoTime.getAsLong();
        for (ChatCompletionProvider provider : providers) {
            if (!provider.isEnabled()) {
                continue;
            }
            // 앞 제공자가 시간을 다 쓰면 사용자를 더 기다리게 하지 않으려고 남은 제공자를 부르지 않음
            long remaining = budgetNanos - (nanoTime.getAsLong() - start);
            if (remaining <= 0) {
                return Optional.empty();
            }
            // 타임아웃까지 가면 예산을 넘기는 제공자는 건너뜀, 뒤에 더 짧은 제공자가 있을 수 있어 계속 봄
            if (remaining < provider.timeoutMs() * 1_000_000L) {
                continue;
            }
            Optional<String> raw = provider.complete(request);
            if (raw.isEmpty() || raw.get().isBlank()) {
                continue;
            }
            Optional<T> parsed = parse.apply(raw.get());
            if (parsed.isPresent()) {
                return parsed;
            }
            // 응답은 왔지만 쓸 수 없는 형식이라 다음 제공자로 넘김, 호출은 제공자가 이미 셌으므로 호출 수에 들지 않는 이름으로 남김
            usage.record(provider.id(), request.schemaName(), AiOutcome.UNUSABLE, 0);
        }
        return Optional.empty();
    }
}
