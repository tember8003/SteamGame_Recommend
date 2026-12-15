package SteamGame.recommend.infra.crawler;

import SteamGame.recommend.infra.crawler.dto.StoreItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CatalogSyncServiceTest {

    final SteamWebApiClient client = mock(SteamWebApiClient.class);
    final StoreItemParser parser = mock(StoreItemParser.class);
    final CatalogUpsertRepository upsert = mock(CatalogUpsertRepository.class);
    final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    final KrwPriceSyncService krw = mock(KrwPriceSyncService.class);
    CatalogSyncService service;

    static StoreItem game(long appid, int reviews) {
        return new StoreItem(appid, "G" + appid, null, null, false, false, null, null, null, null, null,
                reviews, null, null, List.of());
    }

    @BeforeEach
    void setUp() {
        CrawlerProperties p = new CrawlerProperties();
        p.setCatalogPageSize(2);
        p.setCatalogMaxPages(5);
        p.setCatalogCallDelayMs(0);
        p.setMinReviews(50);
        service = new CatalogSyncService(client, parser, upsert, jdbc, p, krw);
        when(client.fetchTagList()).thenReturn("tags");
        when(parser.parseTagList("tags")).thenReturn(Map.of(1, "Action"));
    }

    static StoreItemParser.QueryPage qp(int raw, List<StoreItem> items) {
        return new StoreItemParser.QueryPage(raw, items, 0, 0);
    }

    static StoreItemParser.QueryPage qp(int raw, List<StoreItem> items, int total) {
        return new StoreItemParser.QueryPage(raw, items, total, 0);
    }

    void page(int start, StoreItemParser.QueryPage result) {
        when(client.fetchQueryPage(start, 2)).thenReturn("p" + start);
        when(parser.parsePage(eq("p" + start), any())).thenReturn(result);
    }

    @Test
    void pageWithNoQualifyingGames_isSkipped_andRunContinues() {
        page(0, qp(2, List.of(game(1, 900), game(2, 800)), 5));
        page(2, qp(2, List.of(game(3, 49), game(4, 10)), 5));
        page(4, qp(1, List.of(game(5, 700)), 5));
        page(6, qp(0, List.of(), 5));

        CatalogSyncService.SyncResult r = service.runSync();

        assertThat(r.stopReason()).isEqualTo(CatalogSyncService.StopReason.END_OF_RESULTS);
        assertThat(r.pages()).isEqualTo(4);
        assertThat(r.saved()).isEqualTo(3);
        verify(upsert).upsertItem(game(5, 700));
        verify(upsert, never()).upsertItem(game(3, 49));
    }

    @Test
    void leadingPagesWithoutQualifyingGames_thenSaves_endsNormally() {
        page(0, qp(2, List.of(game(1, 3), game(2, 0)), 4));
        page(2, qp(2, List.of(game(3, 900), game(4, 800)), 4));
        page(4, qp(0, List.of(), 4));

        CatalogSyncService.SyncResult r = service.runSync();

        assertThat(r.stopReason()).isEqualTo(CatalogSyncService.StopReason.END_OF_RESULTS);
        assertThat(r.saved()).isEqualTo(2);
    }

    @Test
    void mixedPage_savesOnlyQualifying_andContinues() {
        page(0, qp(2, List.of(game(1, 60), game(2, 40)), 2));
        page(2, qp(0, List.of(), 2));

        CatalogSyncService.SyncResult r = service.runSync();

        assertThat(r.stopReason()).isEqualTo(CatalogSyncService.StopReason.END_OF_RESULTS);
        assertThat(r.saved()).isEqualTo(1);
        verify(upsert).upsertItem(game(1, 60));
        verify(upsert, never()).upsertItem(game(2, 40));
    }

    @Test
    void hittingMaxPagesBeforeTheEnd_fails() {
        for (int start = 0; start < 10; start += 2) {
            page(start, qp(2, List.of(game(start + 100, 999)), 100000));
        }

        assertThatThrownBy(() -> service.runSync())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("catalogMaxPages");
        verify(upsert, times(5)).upsertItem(any());
    }

    @Test
    void emptyTagList_abortsBeforeAnyPage() {
        when(parser.parseTagList("tags")).thenReturn(Map.of());

        assertThatThrownBy(() -> service.runSync()).isInstanceOf(IllegalStateException.class);
        verify(client, never()).fetchQueryPage(anyInt(), anyInt());
        verify(upsert, never()).upsertItem(any());
    }

    @Test
    void unparseablePage_failsInsteadOfStopping() {
        page(0, qp(2, List.of()));

        assertThatThrownBy(() -> service.runSync()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void emptyFirstPage_failsInsteadOfReportingSuccess() {
        page(0, qp(0, List.of()));

        assertThatThrownBy(() -> service.runSync()).isInstanceOf(IllegalStateException.class);
        verify(upsert, never()).upsertItem(any());
    }

    @Test
    void oneGameSaveFailure_isCounted_andOthersStillSaved() {
        page(0, qp(2, List.of(game(1, 900), game(2, 800)), 2));
        page(2, qp(0, List.of(), 2));
        doThrow(new RuntimeException("db")).when(upsert).upsertItem(game(1, 900));

        CatalogSyncService.SyncResult r = service.runSync();

        assertThat(r.failed()).isEqualTo(1);
        assertThat(r.saved()).isEqualTo(1);
        verify(upsert).upsertItem(game(2, 800));
    }

    // 저장 실패한 게임도 Steam 이 돌려준 것이라 본 시각을 남겨야 판정에서 숨겨지지 않음
    @Test
    void saveFailure_stillMarksSeen() {
        page(0, qp(2, List.of(game(1, 900), game(2, 800)), 2));
        page(2, qp(0, List.of(), 2));
        doThrow(new RuntimeException("db")).when(upsert).upsertItem(game(1, 900));

        service.runSync();

        verify(upsert).markSeen(1L);
        verify(upsert, never()).markSeen(2L);
    }

    // 본 시각 기록까지 실패해도 그 게임 하나 때문에 실행 전체를 멈추지 않음
    @Test
    void markSeenFailure_isSwallowed() {
        page(0, qp(2, List.of(game(1, 900), game(2, 800)), 2));
        page(2, qp(0, List.of(), 2));
        doThrow(new RuntimeException("db")).when(upsert).upsertItem(game(1, 900));
        doThrow(new RuntimeException("db")).when(upsert).markSeen(1L);

        CatalogSyncService.SyncResult r = service.runSync();

        assertThat(r.failed()).isEqualTo(1);
        verify(upsert).markStale(any(), anyInt(), anyDouble());
    }

    @Test
    void apiFailureMidRun_propagates() {
        page(0, qp(2, List.of(game(1, 900))));
        when(client.fetchQueryPage(2, 2)).thenThrow(new RuntimeException("429 exhausted"));

        assertThatThrownBy(() -> service.runSync()).hasMessageContaining("429");
        verify(upsert).upsertItem(game(1, 900));
    }

    @Test
    void emptyPageAfterTotal_endsNormally() {
        page(0, qp(2, List.of(game(1, 900), game(2, 800)), 3));
        page(2, qp(1, List.of(game(3, 700)), 3));
        page(4, qp(0, List.of(), 3));

        CatalogSyncService.SyncResult r = service.runSync();

        assertThat(r.stopReason()).isEqualTo(CatalogSyncService.StopReason.END_OF_RESULTS);
        assertThat(r.saved()).isEqualTo(3);
    }

    @Test
    void emptyPageBeforeTotal_midRun_fails() {
        page(0, qp(2, List.of(game(1, 900), game(2, 800)), 100000));
        page(2, qp(0, List.of(), 100000));

        assertThatThrownBy(() -> service.runSync())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("page 1");
    }

    @Test
    void emptyPageWithNoTotal_evenAfterSaves_fails() {
        page(0, qp(2, List.of(game(1, 900), game(2, 800))));
        page(2, qp(0, List.of()));

        assertThatThrownBy(() -> service.runSync()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void wholeRunWithNothingQualifying_fails() {
        page(0, qp(2, List.of(game(1, 0), game(2, 10)), 4));
        page(2, qp(2, List.of(game(3, 5), game(4, 1)), 4));
        page(4, qp(0, List.of(), 4));

        assertThatThrownBy(() -> service.runSync())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("리뷰 기준");
        verify(upsert, never()).upsertItem(any());
    }

    @Test
    void allUpsertsFailOnAPage_fails_withLastCause() {
        page(0, qp(2, List.of(game(1, 900), game(2, 800))));
        RuntimeException dbError = new RuntimeException("db down");
        doThrow(dbError).when(upsert).upsertItem(any());

        assertThatThrownBy(() -> service.runSync())
                .isInstanceOf(IllegalStateException.class)
                .hasCause(dbError);
    }

    @Test
    void crawlLogStartFailure_failsRun() {
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class)))
                .thenThrow(new RuntimeException("no table"));

        assertThatThrownBy(() -> service.runSync())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("crawl_log");
        verify(client, never()).fetchTagList();
    }

    @Test
    void successNote_carriesLabelSkippedAndUnknownTags() {
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(7L);
        page(0, new StoreItemParser.QueryPage(3, List.of(game(1, 900), game(2, 800)), 4, 4));
        page(2, qp(2, List.of(game(3, 1), game(4, 2)), 4));
        page(4, qp(0, List.of(), 4));

        service.runSync();

        verify(jdbc).update(anyString(), any(), eq(2), eq(0),
                eq("pages=3 stop=end-of-results skipped=1 unknownTags=4 krw=0 stale=0"), eq(7L));
    }

    @Test
    void stopReason_labels() {
        assertThat(CatalogSyncService.StopReason.values()).hasSize(1);
        assertThat(CatalogSyncService.StopReason.END_OF_RESULTS.label()).isEqualTo("end-of-results");
    }

    // 달러 수집을 끝낸 뒤 원화 가격을 덮고, 고친 수를 note 에 남긴다
    @Test
    void afterCatalog_runsKrwPass_andRecordsCountInNote() {
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(7L);
        page(0, qp(1, List.of(game(1, 900)), 1));
        page(2, qp(0, List.of(), 1));
        when(krw.run()).thenReturn(7);

        service.runSync();

        verify(krw).run();
        verify(jdbc).update(anyString(), any(), anyInt(), anyInt(), contains("krw=7"), any());
    }

    // 원화 패스가 실패하면 작업을 실패로 남겨 알림이 가게 한다, 달러 수집 결과는 이미 저장돼 있다
    @Test
    void krwPassFailure_failsTheRun() {
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(7L);
        page(0, qp(1, List.of(game(1, 900)), 1));
        page(2, qp(0, List.of(), 1));
        when(krw.run()).thenThrow(new IllegalStateException("원화 가격 page 3 에서 결과가 비어 있음"));

        assertThatThrownBy(() -> service.runSync()).hasMessageContaining("원화");
        verify(upsert).upsertItem(any());
        verify(jdbc).update(anyString(), any(), anyInt(), anyInt(), startsWith("FAILED:"), any());
    }

    // 실행 시작 시각을 기준으로 넘겨야 실행이 길어도 이번에 본 게임이 오래된 것으로 잡히지 않음
    @Test
    void successfulRun_marksStaleWithRunStart_andRecordsCountInNote() {
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(7L);
        page(0, qp(1, List.of(game(1, 900)), 1));
        page(2, qp(0, List.of(), 1));
        when(upsert.markStale(any(), anyInt(), anyDouble())).thenReturn(42);

        Instant before = Instant.now();
        service.runSync();
        Instant after = Instant.now();

        ArgumentCaptor<Instant> started = ArgumentCaptor.forClass(Instant.class);
        verify(upsert).markStale(started.capture(), eq(3), eq(0.2));
        assertThat(started.getValue()).isBetween(before, after);
        verify(jdbc).update(anyString(), any(), anyInt(), anyInt(), endsWith(" stale=42"), any());
    }

    // 중간에 실패한 실행은 일부만 본 상태라 표시를 바꾸면 멀쩡한 게임이 숨겨짐
    @Test
    void failedRun_doesNotMarkStale() {
        page(0, qp(2, List.of(game(1, 900), game(2, 800)), 100000));
        page(2, qp(0, List.of(), 100000));

        assertThatThrownBy(() -> service.runSync()).isInstanceOf(IllegalStateException.class);
        verify(upsert, never()).markStale(any(), anyInt(), anyDouble());
    }

    // 비율 상한에 걸리면 작업 전체를 실패로 남겨 알림이 가게 함
    @Test
    void markStaleFailure_failsRun() {
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(7L);
        page(0, qp(1, List.of(game(1, 900)), 1));
        page(2, qp(0, List.of(), 1));
        when(upsert.markStale(any(), anyInt(), anyDouble())).thenThrow(new IllegalStateException("오래된 게임 비율이 상한을 넘음"));

        assertThatThrownBy(() -> service.runSync()).hasMessageContaining("상한");
        verify(jdbc).update(anyString(), any(), anyInt(), anyInt(), startsWith("FAILED:"), any());
    }
}
