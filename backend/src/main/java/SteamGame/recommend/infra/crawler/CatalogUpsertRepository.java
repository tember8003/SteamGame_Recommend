package SteamGame.recommend.infra.crawler;

import SteamGame.recommend.infra.crawler.dto.AppTag;
import SteamGame.recommend.infra.crawler.dto.PriceOffer;
import SteamGame.recommend.infra.crawler.dto.StoreItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

@Repository
public class CatalogUpsertRepository {

    private final JdbcTemplate jdbc;

    public CatalogUpsertRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // 응답에 빠질 수 있는 칸은 COALESCE 로 기존 값을 지킴
    // is_free 는 스팀이 유료 게임에서 필드를 빼므로 없으면 false 로 보고 그대로 덮음
    // 가격은 무료면 null 로 비우고 유료인데 값이 없으면 기존 값을 지킴
    // korean_support 는 언어 목록이 없어 null 이면 기존 값을 지키고 새 행은 false 로 넣음, 칼럼이 NOT NULL 이라 필요함
    // content_updated_at 은 Steam 이 직접 주는 이름과 설명이 실제로 달라질 때만 찍음, 재임베딩의 기준이라 매일 같은 값이 다시 들어와도 그대로 둠
    // 태그는 상위 20개 구성이 자주 바뀌어 넣으면 대량 재임베딩이 생기므로 뺌, 장르도 상위 20개 태그에서 가중치 순으로 뽑은 값이라 같은 이유로 뺌
    // 그래서 태그와 장르만 바뀐 게임은 임베딩 글의 Tags, Genres 줄이 다음 설명 변경 때까지 예전 값으로 남음, 태그 구조는 GNN 벡터가 따로 반영함
    // SET 의 games.칼럼은 갱신 전 값이라 새 값과 견줄 수 있음, 새 값은 다른 칸과 같은 COALESCE 규칙으로 계산함
    // 할인 칸은 가격과 묶어 다룸, 가격이 오면 할인이 없을 때 비워 끝난 할인을 지우고, 가격이 빠진 날은 가격과 함께 기존 값을 지킴
    // 호환 등급은 platforms 가 빠지면 null 이라 기존 값을 지킴
    private static final String UPSERT_GAME = """
        INSERT INTO games (appid, name, description, image_url, is_free, korean_support, genres, price,
                           release_date, developer, publisher, review_count,
                           original_price, discount_end_at, deck_compat, machine_compat, catalog_seen_at)
        VALUES (?, ?, ?, ?, ?, COALESCE(?::boolean, FALSE), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now())
        ON CONFLICT (appid) DO UPDATE SET
            catalog_seen_at = now(),
            content_updated_at = CASE
                WHEN games.name IS DISTINCT FROM EXCLUDED.name
                  OR games.description IS DISTINCT FROM COALESCE(EXCLUDED.description, games.description)
                THEN now() ELSE games.content_updated_at END,
            name           = EXCLUDED.name,
            description    = COALESCE(EXCLUDED.description, games.description),
            image_url      = COALESCE(EXCLUDED.image_url, games.image_url),
            is_free        = EXCLUDED.is_free,
            korean_support = COALESCE(?::boolean, games.korean_support),
            genres         = COALESCE(EXCLUDED.genres, games.genres),
            price          = CASE WHEN EXCLUDED.is_free THEN NULL ELSE COALESCE(EXCLUDED.price, games.price) END,
            release_date   = COALESCE(EXCLUDED.release_date, games.release_date),
            developer      = COALESCE(EXCLUDED.developer, games.developer),
            publisher      = COALESCE(EXCLUDED.publisher, games.publisher),
            review_count   = EXCLUDED.review_count,
            original_price = CASE WHEN EXCLUDED.is_free THEN NULL
                                  WHEN EXCLUDED.price IS NULL THEN games.original_price
                                  ELSE EXCLUDED.original_price END,
            discount_end_at = CASE WHEN EXCLUDED.is_free THEN NULL
                                   WHEN EXCLUDED.price IS NULL THEN games.discount_end_at
                                   ELSE EXCLUDED.discount_end_at END,
            deck_compat    = COALESCE(EXCLUDED.deck_compat, games.deck_compat),
            machine_compat = COALESCE(EXCLUDED.machine_compat, games.machine_compat)
        RETURNING id
        """;

    // 무료면 원화 가격을 비우고, 유료면 할인 여부와 상관없이 두 칸을 함께 덮어 끝난 할인을 지움
    private static final String UPDATE_KRW = """
        UPDATE games SET
            price_krw          = CASE WHEN ? THEN NULL ELSE ? END,
            original_price_krw = CASE WHEN ? THEN NULL ELSE ? END,
            discount_end_at_krw = CASE WHEN ? THEN NULL ELSE CAST(? AS timestamptz) END
        WHERE appid = ?
        """;

    // 리뷰 본문 칸은 detail 배치 소유라 요약 세 칸만 씀
    private static final String UPSERT_REVIEW_SUMMARY = """
        INSERT INTO reviews (appid, total_reviews, positive_percentage, review_score)
        VALUES (?, ?, ?, ?)
        ON CONFLICT (appid) DO UPDATE SET
            total_reviews       = EXCLUDED.total_reviews,
            positive_percentage = EXCLUDED.positive_percentage,
            review_score        = EXCLUDED.review_score
        """;

    // Steam 이 벤치마크 툴, Wallpaper Engine 같은 앱도 게임 유형으로 줘서, 투표 수 상위 3개 태그로 비게임을 가려 추천 후보에서 뺌
    // 순위가 낮게 붙은 태그까지 보면 진짜 게임이 빠지고, Design & Illustration, Education 처럼 게임에도 흔한 태그는 넣지 않음
    // 목록을 바꾸면 이미 저장된 게임은 다음 수집 때 다시 판정됨, V17 마이그레이션의 기존 데이터 판정도 같은 목록임
    static final List<String> NON_GAME_TAGS = List.of("Utilities", "Software", "Benchmark", "Animation & Modeling",
            "Audio Production", "Video Production", "Photo Editing", "Web Publishing", "Software Training", "Accounting");

    // 입력 순서 대신 저장된 투표 수로 순위를 매겨 마이그레이션 판정과 같게 함
    private static final String MARK_NON_GAME = """
        UPDATE games g SET non_game = EXISTS (
            SELECT 1 FROM (
                SELECT t.name FROM game_tags gt JOIN tags t ON t.id = gt.tag_id
                WHERE gt.game_id = g.id
                ORDER BY gt.votes DESC, t.name
                LIMIT 3
            ) top
            WHERE top.name = ANY (?::text[]))
        WHERE g.id = ?
        """;

    // 원화 패스 결과를 한 번에 씀, 카탈로그에 없는 appid 는 행이 없어 그냥 넘어가고 고친 행 수만 돌려줌
    @Transactional
    public int updateKrwPrices(List<PriceOffer> offers) {
        if (offers.isEmpty()) return 0;
        int[][] counts = jdbc.batchUpdate(UPDATE_KRW, offers, offers.size(), (ps, o) -> {
            ps.setBoolean(1, o.isFree());
            ps.setObject(2, o.price(), Types.INTEGER);
            ps.setBoolean(3, o.isFree());
            ps.setObject(4, o.originalPrice(), Types.INTEGER);
            ps.setBoolean(5, o.isFree());
            ps.setObject(6, o.discountEndAt() == null ? null : o.discountEndAt().atOffset(ZoneOffset.UTC), Types.TIMESTAMP_WITH_TIMEZONE);
            ps.setLong(7, o.appid());
        });
        int updated = 0;
        for (int[] batch : counts) {
            for (int c : batch) {
                if (c > 0) updated += c;
            }
        }
        return updated;
    }

    // 한 번도 안 보였거나 유예 기간 넘게 안 보인 게임, 기준 시각은 이번 실행 시작 기준이라 실행이 길어도 이번에 본 게임은 빠지지 않음
    private static final String STALE_CONDITION = "(catalog_seen_at IS NULL OR catalog_seen_at < ?)";

    // 저장이 실패한 게임도 Steam 이 돌려준 것이라 본 시각만 따로 남김, 안 그러면 일시적 저장 실패로 추천에서 숨겨짐
    public void markSeen(long appid) {
        jdbc.update("UPDATE games SET catalog_seen_at = now() WHERE appid = ?", appid);
    }

    // 성공한 수집 끝에서만 부름, 다시 보인 게임은 상한과 상관없이 먼저 후보로 복귀시킴
    // 상한은 이번에 새로 숨길 행만 셈, 숨긴 행은 지우지 않고 쌓이므로 누적 수로 재면 언젠가 정상 수집도 매일 실패함
    // 새로 숨길 비율이 상한을 넘으면 Steam 응답 이상으로 보고 숨기지 않고 예외로 실행을 실패시킴(알림이 감), 앞의 복귀는 롤백하지 않음
    @Transactional(noRollbackFor = IllegalStateException.class)
    public int markStale(Instant runStartedAt, int graceDays, double maxRatio) {
        Timestamp cutoff = Timestamp.from(runStartedAt.minus(Duration.ofDays(graceDays)));
        jdbc.update("UPDATE games SET catalog_stale = false WHERE catalog_stale AND NOT " + STALE_CONDITION, cutoff);

        Map<String, Object> counts = jdbc.queryForMap("SELECT count(*) FILTER (WHERE NOT catalog_stale AND "
                + STALE_CONDITION + ") AS newly, count(*) AS total FROM games", cutoff);
        long newly = ((Number) counts.get("newly")).longValue();
        long total = ((Number) counts.get("total")).longValue();
        if (total > 0 && (double) newly / total > maxRatio) {
            throw new IllegalStateException("새로 숨길 게임 비율이 상한을 넘음: " + newly + "/" + total + " > " + maxRatio);
        }
        jdbc.update("UPDATE games SET catalog_stale = true WHERE NOT catalog_stale AND " + STALE_CONDITION, cutoff);
        return jdbc.queryForObject("SELECT count(*) FROM games WHERE catalog_stale", Integer.class);
    }

    @Transactional
    public void upsertItem(StoreItem s) {
        Long gameId = jdbc.queryForObject(UPSERT_GAME, Long.class,
                s.appid(), s.name(), s.description(), s.imageUrl(), s.isFree(), s.koreanSupport(),
                s.genres(), s.price(),
                s.releaseDate() == null ? null : java.sql.Date.valueOf(s.releaseDate()),
                s.developer(), s.publisher(), s.reviewCount(),
                s.originalPrice(),
                s.discountEndAt() == null ? null : Timestamp.from(s.discountEndAt()),
                s.deckCompat(), s.machineCompat(),
                s.koreanSupport());

        jdbc.update(UPSERT_REVIEW_SUMMARY, s.appid(), s.reviewCount(), s.positivePercentage(), s.reviewScore());

        // 태그가 비면 일시적 응답 누락일 수 있어 기존 태그를 지키려고 교체를 건너뜀
        if (s.tags().isEmpty()) return;

        // 한 문장 안에서 같은 행을 두 번 쓰면 오류가 나서 이름이 겹치면 앞의 것만 남김, 스팀은 가중치 큰 순으로 줌
        Map<String, Integer> byName = new LinkedHashMap<>();
        for (AppTag tag : s.tags()) byName.putIfAbsent(tag.name(), tag.votes());
        String[] names = byName.keySet().toArray(String[]::new);
        Integer[] votes = byName.values().toArray(Integer[]::new);

        // 게임 3만 개를 매일 도는 배치라 태그마다 SQL 을 보내지 않고 배열로 한 번에 씀
        // 이미 있는 태그 이름은 DO NOTHING 으로 넘겨 tags 테이블에 쓰기가 생기지 않게 함
        jdbc.update("DELETE FROM game_tags WHERE game_id = ?", gameId);
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO tags (name) SELECT unnest(?::text[]) ON CONFLICT (name) DO NOTHING");
            ps.setArray(1, con.createArrayOf("text", names));
            return ps;
        });
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("""
                INSERT INTO game_tags (game_id, tag_id, votes)
                SELECT ?, t.id, v.votes
                FROM unnest(?::text[], ?::int[]) AS v(name, votes)
                JOIN tags t ON t.name = v.name""");
            ps.setLong(1, gameId);
            ps.setArray(2, con.createArrayOf("text", names));
            ps.setArray(3, con.createArrayOf("integer", votes));
            return ps;
        });
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(MARK_NON_GAME);
            ps.setArray(1, con.createArrayOf("text", NON_GAME_TAGS.toArray(String[]::new)));
            ps.setLong(2, gameId);
            return ps;
        });
    }
}
