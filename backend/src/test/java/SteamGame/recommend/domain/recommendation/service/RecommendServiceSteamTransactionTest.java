package SteamGame.recommend.domain.recommendation.service;

import SteamGame.recommend.infra.api.SteamApiService;
import SteamGame.recommend.support.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

// 트랜잭션 안에서 Steam 을 부르면 응답을 기다리는 동안 DB 커넥션을 쥐고 있어, Steam 이 느릴 때 풀(10개)이 바닥나 사이트 전체가 멈춘다
@SpringBootTest(properties = {"steam.api.key=test", "spring.ai.google.api-key=test"})
class RecommendServiceSteamTransactionTest extends PostgresTestBase {

    private static final String STEAM_ID = "76561198000001234";

    @MockitoBean SteamApiService steamApiService;
    @Autowired RecommendService recommendService;

    @Test
    void recentPlay_callsSteamOutsideTransaction() {
        List<Boolean> txActiveDuringSteamCall = new ArrayList<>();
        when(steamApiService.getRecentPlayedGameIds(STEAM_ID)).thenAnswer(inv -> {
            txActiveDuringSteamCall.add(TransactionSynchronizationManager.isActualTransactionActive());
            return List.of();
        });
        when(steamApiService.getOwnedGameIds(STEAM_ID)).thenAnswer(inv -> {
            txActiveDuringSteamCall.add(TransactionSynchronizationManager.isActualTransactionActive());
            return List.of();
        });

        // 최근 플레이가 없으면 404 로 끝나지만 그 전에 Steam 호출 두 번은 이미 일어난다
        assertThatThrownBy(() -> recommendService.recommendByRecentPlay(STEAM_ID, 0, false, false, Set.of()))
                .isInstanceOf(ResponseStatusException.class);

        assertThat(txActiveDuringSteamCall).containsExactly(false, false);
    }
}
