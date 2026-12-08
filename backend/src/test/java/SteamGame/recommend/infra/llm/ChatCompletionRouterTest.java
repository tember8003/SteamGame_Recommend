package SteamGame.recommend.infra.llm;

import SteamGame.recommend.domain.ops.AiUsageRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatCompletionRouterTest {

    static final long BUDGET_MS = 10_000;

    ChatCompletionProvider groq = mock(ChatCompletionProvider.class);
    ChatCompletionProvider gemini = mock(ChatCompletionProvider.class);
    AiUsageRecorder usage = mock(AiUsageRecorder.class);
    AtomicLong nanos = new AtomicLong();

    // "ok" 로 시작하는 응답만 유효로 보는 파서
    Function<String, Optional<String>> parse = s -> s.startsWith("ok") ? Optional.of(s) : Optional.empty();

    @BeforeEach
    void setUp() {
        when(groq.id()).thenReturn("groq");
        when(gemini.id()).thenReturn("gemini");
        when(groq.isEnabled()).thenReturn(true);
        when(gemini.isEnabled()).thenReturn(true);
    }

    private ChatCompletionRouter router() {
        return new ChatCompletionRouter(List.of(groq, gemini), usage, BUDGET_MS, nanos::get);
    }

    private ChatRequest req() {
        return new ChatRequest("sys", "user", "tags", Map.of(), 0, 512);
    }

    @Test
    void validResultStopsChain() {
        when(groq.complete(any())).thenReturn(Optional.of("ok-groq"));

        assertThat(router().complete(req(), parse)).contains("ok-groq");
        verify(gemini, never()).complete(any());
    }

    @Test
    void emptyResultFallsToNext() {
        when(groq.complete(any())).thenReturn(Optional.empty());
        when(gemini.complete(any())).thenReturn(Optional.of("ok-gemini"));

        assertThat(router().complete(req(), parse)).contains("ok-gemini");
    }

    @Test
    void invalidResultFallsThroughToNextProvider() {
        when(groq.complete(any())).thenReturn(Optional.of("not json"));
        when(gemini.complete(any())).thenReturn(Optional.of("ok-gemini"));

        assertThat(router().complete(req(), parse)).contains("ok-gemini");
        // 그 호출은 제공자가 이미 셌으므로 호출 수에 다시 들어가지 않는 이름으로 남긴다
        verify(usage).record(eq("groq"), eq("tags"), eq("unusable"), eq(0L));
    }

    @Test
    void allFailReturnsEmpty() {
        when(groq.complete(any())).thenReturn(Optional.of("bad"));
        when(gemini.complete(any())).thenReturn(Optional.empty());

        assertThat(router().complete(req(), parse)).isEmpty();
    }

    @Test
    void disabledProviderSkipped() {
        when(groq.isEnabled()).thenReturn(false);
        when(gemini.complete(any())).thenReturn(Optional.of("ok-gemini"));

        assertThat(router().complete(req(), parse)).contains("ok-gemini");
        verify(groq, never()).complete(any());
    }

    @Test
    void budgetExceededSkipsRemainingProviders() {
        when(groq.complete(any())).thenAnswer(inv -> {
            nanos.addAndGet(11_000_000_000L);
            return Optional.empty();
        });

        assertThat(router().complete(req(), parse)).isEmpty();
        verify(gemini, never()).complete(any());
    }

    // 남은 시간이 그 제공자의 타임아웃보다 짧으면 불러도 예산 안에 끝난다는 보장이 없어 부르지 않는다
    @Test
    void remainingBudgetShorterThanProviderTimeoutSkipsIt() {
        when(gemini.timeoutMs()).thenReturn(6_000L);
        when(groq.complete(any())).thenAnswer(inv -> {
            nanos.addAndGet(4_500_000_000L);
            return Optional.empty();
        });

        assertThat(router().complete(req(), parse)).isEmpty();
        verify(gemini, never()).complete(any());
    }

    // 운영 값(예산 12초, Groq 와 Gemini 5초, Claude 6초)에서 앞 제공자 하나가 타임아웃으로 끝나도 다음 대체 경로가 남아야 한다
    @Test
    void productionBudgetKeepsNextFallbackAfterOneTimeout() {
        ChatCompletionProvider claude = mock(ChatCompletionProvider.class);
        when(claude.id()).thenReturn("claude");
        when(claude.isEnabled()).thenReturn(true);
        when(groq.timeoutMs()).thenReturn(5_000L);
        when(gemini.timeoutMs()).thenReturn(5_000L);
        when(claude.timeoutMs()).thenReturn(6_000L);
        when(groq.complete(any())).thenAnswer(inv -> {
            nanos.addAndGet(5_050_000_000L);
            return Optional.empty();
        });
        when(gemini.complete(any())).thenAnswer(inv -> {
            nanos.addAndGet(100_000_000L);
            return Optional.empty();
        });
        when(claude.complete(any())).thenReturn(Optional.of("ok-claude"));

        ChatCompletionRouter router = new ChatCompletionRouter(List.of(groq, gemini, claude), usage, 12_000, nanos::get);

        assertThat(router.complete(req(), parse)).contains("ok-claude");
        // Gemini 를 건너뛰어도 Claude 가 답해 통과할 수 있으므로 Gemini 가 실제로 불렸는지 따로 본다
        verify(gemini).complete(any());
    }

    @Test
    void withinBudgetStillTriesNext() {
        when(groq.complete(any())).thenAnswer(inv -> {
            nanos.addAndGet(9_000_000_000L);
            return Optional.empty();
        });
        when(gemini.complete(any())).thenReturn(Optional.of("ok-gemini"));

        assertThat(router().complete(req(), parse)).contains("ok-gemini");
        verify(usage, never()).record(anyString(), anyString(), eq("unusable"), anyLong());
    }
}
