package SteamGame.recommend.domain.game.repository;

import SteamGame.recommend.domain.game.MainPool;
import SteamGame.recommend.domain.game.entity.Game;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

// 추천 후보 쿼리는 모두 NOT g.non_game 으로 벤치마크 툴 같은 비게임 앱을, NOT g.catalog_stale 로 카탈로그에서 사라져 가격이 멈춘 게임을 빼고, 이름 검색과 appid 조회는 그대로 찾게 둠
// 리뷰 50개 미만 게임도 같은 표에 있어 요청값과 무관하게 MainPool.REVIEW_FLOOR 로 하한을 강제함, 후보 쿼리를 더하면 MainPoolFloorTest 에도 더함
@Repository
public interface GameRepository extends JpaRepository<Game, Long> {
    @Query(value = """
    SELECT g.* FROM games g
    JOIN game_tags gt ON g.id = gt.game_id
    JOIN tags t ON t.id = gt.tag_id
    INNER JOIN reviews r ON g.appid = r.appid 
    WHERE (:tagCount = 0 OR t.name IN :tagNames)
        AND NOT g.non_game AND NOT g.catalog_stale
        AND r.total_reviews >= """ + MainPool.REVIEW_FLOOR + """
        AND (:korean_check IS NULL OR g.korean_support = :korean_check)
        AND (:free IS NULL OR g.is_free = :free)
        AND (
            :excluded_check = false
            OR NOT EXISTS (
                SELECT 1
                FROM game_tags gt2
                JOIN tags t2 ON t2.id = gt2.tag_id
                WHERE gt2.game_id = g.id
                  AND t2.name IN (:excludedTag)
            )
        )
    GROUP BY g.id
    HAVING (:tagCount = 0 OR COUNT(DISTINCT t.name) = :tagCount)
    ORDER BY RANDOM()
    LIMIT 15
""", nativeQuery = true)
    // 제외 목록에 걸리는 몫을 빼고도 결과 6개를 채우도록 후보를 15개 뽑는다
    List<Game> findRandomGameByTags(@Param("tagNames") List<String> tagNames,
                                        @Param("tagCount") long tagCount, @Param("review") int review,
                                        @Param("korean_check") Boolean korean_check,
                                        @Param("free") Boolean free,
                                        @Param("excluded_check") Boolean excluded_check,
                                        @Param("excludedTag") List<String> excludedTag);

    // 자연어 추천의 태그 검색, 태그가 10개까지 오므로 모두 가진 게임 대신 많이 겹치는 게임부터 고름
    // excludeAppids 가 비면 IN () 이 문법 오류라 호출하는 쪽이 -1 하나를 넘김
    @Query(value = """
    SELECT g.* FROM games g
    JOIN game_tags gt ON g.id = gt.game_id
    JOIN tags t ON t.id = gt.tag_id
    INNER JOIN reviews r ON g.appid = r.appid
    WHERE t.name IN :tagNames
        AND NOT g.non_game AND NOT g.catalog_stale
        AND r.total_reviews >= """ + MainPool.REVIEW_FLOOR + """
        AND (:korean_check IS NULL OR g.korean_support = :korean_check)
        AND (:free IS NULL OR g.is_free = :free)
        AND g.appid NOT IN :excludeAppids
    GROUP BY g.id
    ORDER BY COUNT(DISTINCT t.name) DESC, RANDOM()
    LIMIT 10
""", nativeQuery = true)
    List<Game> findGamesByTagOverlap(@Param("tagNames") List<String> tagNames,
                                     @Param("review") int review,
                                     @Param("korean_check") Boolean korean_check,
                                     @Param("free") Boolean free,
                                     @Param("excludeAppids") List<Long> excludeAppids);

    //Search for the game name case-insensitively
    Optional<Game> findByNameIgnoreCase(String name);

    Optional<Game> findByAppid(long appid);

    // 자동완성용, 고른 게임이 비슷한 게임 추천의 시드가 되므로 리뷰 하한을 함께 받음
    List<Game> findByNameStartingWithIgnoreCaseAndReviewCountGreaterThanEqual(String prefix, Integer minReviews,
                                                                              Pageable pageable);

    @Query("SELECT g FROM Game g WHERE g.appid IN :appIds")
    List<Game> findByAppidIn(@Param("appIds") List<Long> appIds);

    @Query("""
    SELECT new map(g.appid as appId, COUNT(gt) as tagCount)
    FROM Game g
    JOIN GameTag gt ON g.id = gt.game.id
    WHERE g.appid IN :appIds
    GROUP BY g.appid""")
    List<Map<String, Object>> findTagCountsByAppids(@Param("appIds") List<Long> appids);

    @Query(value = """
    SELECT g.* FROM games g
    INNER JOIN reviews r ON g.appid = r.appid 
    WHERE r.total_reviews >= """ + MainPool.REVIEW_FLOOR + """
        AND NOT g.non_game AND NOT g.catalog_stale
        AND (:korean_check IS NULL OR g.korean_support = :korean_check)
        AND (:free IS NULL OR g.is_free = :free)
    ORDER BY RANDOM()
    LIMIT 50
""", nativeQuery = true)
    List<Game> findRandomGamesWithoutTags(@Param("review") int review,
                                          @Param("korean_check") Boolean korean_check,
                                          @Param("free") Boolean free);

    // 리뷰 맞히기 정답 후보, 긍정, 부정 리뷰 본문과 이미지가 모두 있는 게임만 무작위로 고른다
    // 50개는 7라운드에 필요한 정답 7개보다 넉넉하게 잡아, 보기 부족으로 건너뛰는 후보가 있어도 라운드를 채우려는 값이다
    @Query(value = """
    SELECT g.* FROM games g
    INNER JOIN reviews r ON g.appid = r.appid
    WHERE r.total_reviews >= """ + MainPool.REVIEW_FLOOR + """
        AND NOT g.non_game AND NOT g.catalog_stale
        AND r.positive_review_text IS NOT NULL AND r.positive_review_text <> ''
        AND r.negative_review_text IS NOT NULL AND r.negative_review_text <> ''
        AND g.image_url IS NOT NULL AND g.image_url <> ''
    ORDER BY RANDOM()
    LIMIT 50
""", nativeQuery = true)
    List<Game> findReviewGuessCandidates(@Param("review") int review);

    // 코사인 유사도 최근접 상위 k개. 하드 필터는 태그 매칭 대신 임베딩 유사도로 정렬.
    // 빈 exclude 집합은 excludeCount=0 가드로 NOT IN 을 무력화(sentinel [-1] 바인딩)
    @Query(value = """
    SELECT g.* FROM games g
    INNER JOIN reviews r ON g.appid = r.appid
    WHERE g.embedding IS NOT NULL
        AND NOT g.non_game AND NOT g.catalog_stale
        AND r.total_reviews >= """ + MainPool.REVIEW_FLOOR + """
        AND (:korean_check IS NULL OR g.korean_support = :korean_check)
        AND (:free IS NULL OR g.is_free = :free)
        AND (:excludeCount = 0 OR g.appid NOT IN (:excludeAppids))
        AND (
            :excluded_check = false
            OR NOT EXISTS (
                SELECT 1
                FROM game_tags gt2
                JOIN tags t2 ON t2.id = gt2.tag_id
                WHERE gt2.game_id = g.id
                  AND t2.name IN (:excludedTag)
            )
        )
    ORDER BY g.embedding <=> CAST(:qvec AS vector)
    LIMIT :k
""", nativeQuery = true)
    List<Game> findNearestByVector(@Param("qvec") String qvec,
                                   @Param("review") int review,
                                   @Param("korean_check") Boolean korean_check,
                                   @Param("free") Boolean free,
                                   @Param("excludeAppids") List<Long> excludeAppids,
                                   @Param("excludeCount") int excludeCount,
                                   @Param("excluded_check") boolean excluded_check,
                                   @Param("excludedTag") List<String> excludedTag,
                                   @Param("k") int k);

    // 태그 구조 벡터(GNN) 최근접, 비슷한 게임 추천의 GNN 순위기가 쓴다
    // 비슷한 게임 추천은 제외 태그를 쓰지 않아 그 조건은 넣지 않음
    @Query(value = """
    SELECT g.* FROM games g
    INNER JOIN reviews r ON g.appid = r.appid
    WHERE g.tag_embedding IS NOT NULL
        AND NOT g.non_game AND NOT g.catalog_stale
        AND r.total_reviews >= """ + MainPool.REVIEW_FLOOR + """
        AND (:korean_check IS NULL OR g.korean_support = :korean_check)
        AND (:free IS NULL OR g.is_free = :free)
        AND (:excludeCount = 0 OR g.appid NOT IN (:excludeAppids))
    ORDER BY g.tag_embedding <=> CAST(:qvec AS vector)
    LIMIT :k
""", nativeQuery = true)
    List<Game> findNearestByTagVector(@Param("qvec") String qvec,
                                      @Param("review") int review,
                                      @Param("korean_check") Boolean korean_check,
                                      @Param("free") Boolean free,
                                      @Param("excludeAppids") List<Long> excludeAppids,
                                      @Param("excludeCount") int excludeCount,
                                      @Param("k") int k);

    // 최적 매칭의 추가 필터, 두 매칭 쿼리가 같은 조건을 쓰도록 한곳에 둠
    // 예산은 budgetKrw 로 원화와 달러 칸 중 하나와 비교하고, 종료 시각이 지난 할인은 원래 가격으로 봐 끝난 세일가로 예산을 통과하지 않게 함
    // onSale 은 saleKrw 로 고른 통화 칸에 원래 가격이 있고 그 통화의 할인이 아직 끝나지 않은 게임만 남김
    // deckOk 는 스팀 덱 등급이 플레이 가능(2) 이상인 게임만, hiddenGem 은 리뷰 수가 적고 긍정 비율이 높은 게임만 남김
    String MATCH_FILTERS = """
        AND (:budgetCents IS NULL OR g.is_free = true OR (
            CASE WHEN :budgetKrw THEN
                CASE WHEN g.original_price_krw IS NOT NULL AND g.discount_end_at_krw <= now()
                     THEN g.original_price_krw ELSE g.price_krw END
            ELSE
                CASE WHEN g.original_price IS NOT NULL AND g.discount_end_at <= now()
                     THEN g.original_price ELSE g.price END
            END) <= :budgetCents)
        AND (:onSale = false OR (CASE WHEN :saleKrw
            THEN g.original_price_krw IS NOT NULL AND (g.discount_end_at_krw IS NULL OR g.discount_end_at_krw > now())
            ELSE g.original_price IS NOT NULL AND (g.discount_end_at IS NULL OR g.discount_end_at > now()) END))
        AND (:deckOk = false OR g.deck_compat >= 2)
        AND (:hiddenGem = false OR (r.total_reviews <= :gemMaxReviews AND r.positive_percentage >= :gemMinPositive))
        AND (:includeTagCount = 0 OR (
            SELECT COUNT(DISTINCT ti.name)
            FROM game_tags gti
            JOIN tags ti ON ti.id = gti.tag_id
            WHERE gti.game_id = g.id
              AND ti.name IN (:includeTags)
        ) = :includeTagCount)
    """;

    // 예산과 코옵 하드필터를 더한 임베딩 최근접 정렬, 예산 지정 시 price가 null인 게임은 무료가 아니면 자동 제외됨
    // requireCoop=false면 coopTags에 sentinel(__none__)을 바인딩해 IN()이 비는 상황을 피함
    @Query(value = """
    SELECT g.* FROM games g
    INNER JOIN reviews r ON g.appid = r.appid
    WHERE g.embedding IS NOT NULL
        AND NOT g.non_game AND NOT g.catalog_stale
        AND r.total_reviews >= """ + MainPool.REVIEW_FLOOR + """
        AND (:korean IS NULL OR g.korean_support = :korean)
        AND (:free IS NULL OR g.is_free = :free)
        AND (
            :requireCoop = false
            OR EXISTS (
                SELECT 1
                FROM game_tags gtc
                JOIN tags tc ON tc.id = gtc.tag_id
                WHERE gtc.game_id = g.id
                  AND tc.name IN (:coopTags)
            )
        )
        AND (:excludeCount = 0 OR g.appid NOT IN (:excludeAppids))
        AND (
            :excludedCheck = false
            OR NOT EXISTS (
                SELECT 1
                FROM game_tags gt2
                JOIN tags t2 ON t2.id = gt2.tag_id
                WHERE gt2.game_id = g.id
                  AND t2.name IN (:excludedTag)
            )
        )
    """ + MATCH_FILTERS + """
    ORDER BY g.embedding <=> CAST(:qvec AS vector)
    LIMIT :k
""", nativeQuery = true)
    List<Game> findMatchNearestFiltered(@Param("qvec") String qvec,
                                        @Param("review") int review,
                                        @Param("korean") Boolean korean,
                                        @Param("free") Boolean free,
                                        @Param("budgetCents") Integer budgetCents,
                                        @Param("budgetKrw") boolean budgetKrw,
                                        @Param("requireCoop") boolean requireCoop,
                                        @Param("coopTags") List<String> coopTags,
                                        @Param("excludeAppids") List<Long> excludeAppids,
                                        @Param("excludeCount") int excludeCount,
                                        @Param("excludedCheck") boolean excludedCheck,
                                        @Param("excludedTag") List<String> excludedTag,
                                        @Param("includeTags") List<String> includeTags,
                                        @Param("includeTagCount") int includeTagCount,
                                        @Param("onSale") boolean onSale,
                                        @Param("saleKrw") boolean saleKrw,
                                        @Param("deckOk") boolean deckOk,
                                        @Param("hiddenGem") boolean hiddenGem,
                                        @Param("gemMaxReviews") int gemMaxReviews,
                                        @Param("gemMinPositive") int gemMinPositive,
                                        @Param("k") int k);

    // 추가 필터를 모두 끈 예전 호출 모양, 예산은 달러 칸과 비교함
    default List<Game> findMatchNearest(String qvec, int review, Boolean korean, Boolean free, Integer budgetCents,
                                        boolean requireCoop, List<String> coopTags, List<Long> excludeAppids,
                                        int excludeCount, boolean excludedCheck, List<String> excludedTag, int k) {
        return findMatchNearestFiltered(qvec, review, korean, free, budgetCents, false, requireCoop, coopTags,
                excludeAppids, excludeCount, excludedCheck, excludedTag, List.of("__none__"), 0,
                false, false, false, false, 0, 0, k);
    }

    // 예산과 코옵 하드필터를 더한 품질(리뷰 수) 정렬, 임베딩이 없는 게임도 후보에 포함됨
    // 예산, 코옵, 제외 가드와 추가 필터는 findMatchNearestFiltered 와 동일함
    @Query(value = """
    SELECT g.* FROM games g
    INNER JOIN reviews r ON g.appid = r.appid
    WHERE r.total_reviews >= """ + MainPool.REVIEW_FLOOR + """
        AND NOT g.non_game AND NOT g.catalog_stale
        AND (:korean IS NULL OR g.korean_support = :korean)
        AND (:free IS NULL OR g.is_free = :free)
        AND (
            :requireCoop = false
            OR EXISTS (
                SELECT 1
                FROM game_tags gtc
                JOIN tags tc ON tc.id = gtc.tag_id
                WHERE gtc.game_id = g.id
                  AND tc.name IN (:coopTags)
            )
        )
        AND (:excludeCount = 0 OR g.appid NOT IN (:excludeAppids))
        AND (
            :excludedCheck = false
            OR NOT EXISTS (
                SELECT 1
                FROM game_tags gt2
                JOIN tags t2 ON t2.id = gt2.tag_id
                WHERE gt2.game_id = g.id
                  AND t2.name IN (:excludedTag)
            )
        )
    """ + MATCH_FILTERS + """
    ORDER BY g.review_count DESC NULLS LAST
    LIMIT :k
""", nativeQuery = true)
    List<Game> findMatchByQualityFiltered(@Param("review") int review,
                                          @Param("korean") Boolean korean,
                                          @Param("free") Boolean free,
                                          @Param("budgetCents") Integer budgetCents,
                                          @Param("budgetKrw") boolean budgetKrw,
                                          @Param("requireCoop") boolean requireCoop,
                                          @Param("coopTags") List<String> coopTags,
                                          @Param("excludeAppids") List<Long> excludeAppids,
                                          @Param("excludeCount") int excludeCount,
                                          @Param("excludedCheck") boolean excludedCheck,
                                          @Param("excludedTag") List<String> excludedTag,
                                          @Param("includeTags") List<String> includeTags,
                                          @Param("includeTagCount") int includeTagCount,
                                          @Param("onSale") boolean onSale,
                                          @Param("saleKrw") boolean saleKrw,
                                          @Param("deckOk") boolean deckOk,
                                          @Param("hiddenGem") boolean hiddenGem,
                                          @Param("gemMaxReviews") int gemMaxReviews,
                                          @Param("gemMinPositive") int gemMinPositive,
                                          @Param("k") int k);

    // 추가 필터를 모두 끈 예전 호출 모양, 예산은 달러 칸과 비교함
    default List<Game> findMatchByQuality(int review, Boolean korean, Boolean free, Integer budgetCents,
                                          boolean requireCoop, List<String> coopTags, List<Long> excludeAppids,
                                          int excludeCount, boolean excludedCheck, List<String> excludedTag, int k) {
        return findMatchByQualityFiltered(review, korean, free, budgetCents, false, requireCoop, coopTags,
                excludeAppids, excludeCount, excludedCheck, excludedTag, List.of("__none__"), 0,
                false, false, false, false, 0, 0, k);
    }

}
