package SteamGame.recommend.infra.crawler;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

// 카탈로그 수집 뒤에 같은 목록을 KR 로 한 번 더 훑어 원화 가격만 덮어씀
// 한국어 화면은 원화, 영어 화면은 달러를 보여 주려고 두 나라 가격을 따로 둠, 저장된 게임만 고치고 새 게임은 만들지 않음
@Slf4j
@Service
public class KrwPriceSyncService {

    static final String COUNTRY = "KR";

    private final SteamWebApiClient client;
    private final StoreItemParser parser;
    private final CatalogUpsertRepository upsert;
    private final CrawlerProperties props;

    public KrwPriceSyncService(SteamWebApiClient client, StoreItemParser parser,
                               CatalogUpsertRepository upsert, CrawlerProperties props) {
        this.client = client;
        this.parser = parser;
        this.upsert = upsert;
        this.props = props;
    }

    // 고친 게임 수를 돌려줌, 끝까지 못 돌면 예외를 던져 카탈로그 작업이 실패로 남게 함
    public int run() {
        int size = props.getCatalogPageSize();
        int updated = 0;
        for (int page = 0; page < props.getCatalogMaxPages(); page++) {
            sleep(props.getCatalogCallDelayMs());
            StoreItemParser.PricePage p = parser.parsePricePage(client.fetchPricePage(page * size, size, COUNTRY));
            if (p.rawCount() == 0) {
                // 전체 개수를 다 지난 빈 페이지만 진짜 끝이고, 그 밖의 빈 응답은 요청 제한이나 응답 누락일 수 있음
                if (p.totalMatching() > 0 && (long) page * size >= p.totalMatching()) {
                    log.info("krw prices: {} pages, updated {}", page, updated);
                    return updated;
                }
                throw new IllegalStateException("원화 가격 page " + page + " 에서 결과가 비어 있음, 전체 "
                        + p.totalMatching() + " 개 중 start " + (page * size));
            }
            updated += upsert.updateKrwPrices(p.offers());
        }
        throw new IllegalStateException("catalogMaxPages=" + props.getCatalogMaxPages() + " 에 닿아 원화 가격을 끝까지 돌지 못함");
    }

    private void sleep(long ms) {
        if (ms <= 0) return;
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
