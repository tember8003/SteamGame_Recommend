package SteamGame.recommend.infra.crawler;

import SteamGame.recommend.infra.crawler.dto.PriceOffer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

class KrwPriceSyncServiceTest {

    final SteamWebApiClient client = mock(SteamWebApiClient.class);
    final StoreItemParser parser = mock(StoreItemParser.class);
    final CatalogUpsertRepository upsert = mock(CatalogUpsertRepository.class);
    KrwPriceSyncService service;

    @BeforeEach
    void setUp() {
        CrawlerProperties p = new CrawlerProperties();
        p.setCatalogPageSize(2);
        p.setCatalogMaxPages(5);
        p.setCatalogCallDelayMs(0);
        service = new KrwPriceSyncService(client, parser, upsert, p);
    }

    void page(int start, int raw, List<PriceOffer> offers, int total) {
        when(client.fetchPricePage(start, 2, "KR")).thenReturn("k" + start);
        when(parser.parsePricePage("k" + start)).thenReturn(new StoreItemParser.PricePage(raw, offers, total));
    }

    static PriceOffer offer(long appid) {
        return new PriceOffer(appid, false, 1000, null, null);
    }

    @Test
    void run_walksToEndOfResults_andSumsUpdated() {
        page(0, 2, List.of(offer(1), offer(2)), 3);
        page(2, 1, List.of(offer(3)), 3);
        page(4, 0, List.of(), 3);
        when(upsert.updateKrwPrices(anyList())).thenReturn(2, 1);

        assertThat(service.run()).isEqualTo(3);
        verify(upsert, times(2)).updateKrwPrices(anyList());
    }

    // 전체 개수에 닿기 전에 빈 페이지가 오면 요청 제한이나 누락일 수 있어 실패로 본다
    @Test
    void run_emptyPageBeforeEnd_throws() {
        page(0, 2, List.of(offer(1), offer(2)), 10);
        page(2, 0, List.of(), 10);
        when(upsert.updateKrwPrices(anyList())).thenReturn(2);

        assertThatThrownBy(() -> service.run()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void run_hitsMaxPages_throws() {
        for (int start = 0; start < 10; start += 2) page(start, 2, List.of(offer(start)), 1000);

        assertThatThrownBy(() -> service.run()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("catalogMaxPages");
    }
}
