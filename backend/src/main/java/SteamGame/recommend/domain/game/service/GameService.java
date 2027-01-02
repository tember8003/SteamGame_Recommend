package SteamGame.recommend.domain.game.service;

import SteamGame.recommend.domain.game.dto.GameSearchResponseDTO;
import SteamGame.recommend.domain.game.entity.Review;
import SteamGame.recommend.domain.game.repository.ReviewRepository;
import SteamGame.recommend.domain.recommendation.dto.ReviewResponseDTO;
import SteamGame.recommend.domain.recommendation.dto.SteamAppDTO;
import SteamGame.recommend.domain.game.GamePrice;
import SteamGame.recommend.domain.game.MainPool;
import SteamGame.recommend.domain.game.entity.Game;
import SteamGame.recommend.domain.game.mapper.GameMapper;
import SteamGame.recommend.domain.game.repository.GameRepository;
import SteamGame.recommend.domain.recommendation.MatchConstants;
import SteamGame.recommend.domain.recommendation.dto.RecommendationCriteria;
import SteamGame.recommend.domain.tag.service.TagService;
import SteamGame.recommend.infra.embedding.EmbeddingProperties;
import SteamGame.recommend.infra.embedding.VectorLiterals;
import SteamGame.recommend.infra.embedding.VectorSampler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class GameService {
    private final GameRepository gameRepository;
    private final TagService tagService;
    private final ReviewRepository reviewRepository;
    private final EmbeddingProperties embeddingProperties;

    public GameService(GameRepository gameRepository, TagService tagService, ReviewRepository reviewRepository,
                       EmbeddingProperties embeddingProperties){
        this.gameRepository = gameRepository;
        this.tagService = tagService;
        this.reviewRepository = reviewRepository;
        this.embeddingProperties = embeddingProperties;
    }

    @Transactional(readOnly = true)
    public List<SteamAppDTO> findNonDuplicate(String[] tags,
                                                    int review,
                                                    Boolean korean_check,
                                                    Boolean free_check,
                                                    Boolean excluded_check,
                                                    String[] excludedTag,
                                                    Set<Long> excludeAppids) {
        List<SteamAppDTO> appList= new ArrayList<>();
        List<String> tagList = Arrays.asList(tags);

        List<String> excludedList = (excludedTag != null)
                ? Arrays.asList(excludedTag)
                : Collections.emptyList();

        // 클라 주도 제외 + 호출 내부 로컬 dedup(전역 상태 없음)
        Set<Long> seen = (excludeAppids != null) ? new HashSet<>(excludeAppids) : new HashSet<>();

        int count = 0;
        // 벡터 경로와 개수가 어긋나지 않게 같은 설정값을 따른다
        int need = embeddingProperties.getResultSize();

        while (appList.size() < need && count < 3) {
            List<Game> Games = gameRepository.findRandomGameByTags(tagList,
                    tagList.size(),
                    review,
                    korean_check,
                    free_check,
                    excluded_check,
                    excludedList);
            for (Game g : Games) {
                if (seen.add(g.getAppid())) {
                    appList.add(GameMapper.convertToSteamDTO(g));
                    if (appList.size() == need) {
                        break;
                    }
                }
            }
            count++;
        }

        if(appList.isEmpty()){
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"No new games match your preferences");
        }
        else{
            return appList;
        }
    }

    // 비면 404 로 끝내는 약속은 findNonDuplicate 와 같아서 topUp 의 예외 처리를 그대로 탄다
    @Transactional(readOnly = true)
    public List<SteamAppDTO> findByTagOverlap(String[] tags,
                                              int review,
                                              Boolean koreanCheck,
                                              Boolean freeCheck,
                                              Set<Long> excludeAppids) {
        // 빈 태그로 쿼리하면 IN () 문법 오류가 500 으로 나가고 topUp 의 404 처리도 못 탐
        if (tags == null || tags.length == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No new games match your preferences");
        }
        // NOT IN 목록에 NULL 이 섞이면 모든 행이 걸러지므로 뺌
        List<Long> exclude = excludeAppids == null ? new ArrayList<>()
                : excludeAppids.stream().filter(Objects::nonNull).collect(Collectors.toCollection(ArrayList::new));
        if (exclude.isEmpty()) {
            exclude = List.of(-1L);
        }
        List<SteamAppDTO> appList = gameRepository.findGamesByTagOverlap(
                        Arrays.asList(tags), review, koreanCheck, freeCheck, exclude)
                .stream()
                .limit(embeddingProperties.getResultSize())
                .map(GameMapper::convertToSteamDTO)
                .toList();
        if (appList.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No new games match your preferences");
        }
        return appList;
    }

    // 임베딩 코사인 최근접 상위 poolK 후보를 뽑아 need 개를 균일 샘플. 임베딩된 후보가 없으면 빈 리스트(호출부가 폴백)
    @Transactional(readOnly = true)
    public List<SteamAppDTO> findNearestSampled(float[] qvec,
                                                int review,
                                                Boolean korean_check,
                                                Boolean free_check,
                                                boolean excluded_check,
                                                String[] excludedTag,
                                                Set<Long> excludeAppids,
                                                int poolK,
                                                int need) {
        String qLiteral = VectorLiterals.toPgVector(qvec);

        // 빈 집합이면 sentinel [-1] 바인딩 + excludeCount=0 으로 NOT IN 무력화
        List<Long> excludeList = (excludeAppids == null || excludeAppids.isEmpty())
                ? List.of(-1L)
                : new ArrayList<>(excludeAppids);
        int excludeCount = (excludeAppids != null) ? excludeAppids.size() : 0;

        List<String> excludedList = (excludedTag != null)
                ? Arrays.asList(excludedTag)
                : Collections.emptyList();

        List<Game> pool = gameRepository.findNearestByVector(qLiteral, review, korean_check, free_check,
                excludeList, excludeCount, excluded_check, excludedList, poolK);

        return VectorSampler.sample(pool, need, new Random()).stream()
                .map(GameMapper::convertToSteamDTO)
                .collect(Collectors.toList());
    }

    // 예산, 코옵 하드필터를 더한 임베딩 최근접 후보 poolK개를 그대로 반환, 샘플링은 후속 MatchService 가 담당함
    @Transactional(readOnly = true)
    public List<Game> matchNearestPool(float[] qvec, RecommendationCriteria c, int poolK) {
        String qLiteral = VectorLiterals.toPgVector(qvec);

        // 빈 집합이면 sentinel [-1] 바인딩 + excludeCount=0 으로 NOT IN 을 무력화한다
        List<Long> excludeList = (c.getExcludeAppids() == null || c.getExcludeAppids().isEmpty())
                ? List.of(-1L)
                : new ArrayList<>(c.getExcludeAppids());
        int excludeCount = (c.getExcludeAppids() != null) ? c.getExcludeAppids().size() : 0;

        boolean requireCoop = c.needsCoop();
        // 코옵이 필요 없으면 sentinel 태그로 IN() 이 비는 상황을 피함
        List<String> coopTags = requireCoop ? MatchConstants.COOP_TAGS : List.of("__none__");

        boolean excludedCheck = c.getExcludeTags() != null && !c.getExcludeTags().isEmpty();
        List<String> excludedTag = (c.getExcludeTags() != null) ? c.getExcludeTags() : Collections.emptyList();

        List<String> distinctIncludeTags = distinctIncludeTags(c.getIncludeTags());
        int includeTagCount = distinctIncludeTags.size();
        // 포함 태그가 없으면 sentinel 로 IN() 문법 오류를 피한다
        List<String> includeTags = includeTagCount == 0 ? List.of("__none__") : distinctIncludeTags;

        return gameRepository.findMatchNearestFiltered(qLiteral, c.getReview(), c.getKorean(), c.getFree(),
                c.getBudgetCents(), c.getBudgetCurrency() == GamePrice.Currency.KRW, requireCoop, coopTags,
                excludeList, excludeCount, excludedCheck, excludedTag, includeTags, includeTagCount,
                c.isOnSale(), c.getCurrency() == GamePrice.Currency.KRW, c.isDeckOk(), c.isHiddenGem(),
                MatchConstants.HIDDEN_GEM_MAX_REVIEWS, MatchConstants.HIDDEN_GEM_MIN_POSITIVE, poolK);
    }

    // 예산, 코옵 하드필터를 더한 품질(리뷰 수) 후보 poolK개를 그대로 반환, 임베딩이 없어도 후보에 포함됨
    @Transactional(readOnly = true)
    public List<Game> matchQualityPool(RecommendationCriteria c, int poolK) {
        List<Long> excludeList = (c.getExcludeAppids() == null || c.getExcludeAppids().isEmpty())
                ? List.of(-1L)
                : new ArrayList<>(c.getExcludeAppids());
        int excludeCount = (c.getExcludeAppids() != null) ? c.getExcludeAppids().size() : 0;

        boolean requireCoop = c.needsCoop();
        List<String> coopTags = requireCoop ? MatchConstants.COOP_TAGS : List.of("__none__");

        boolean excludedCheck = c.getExcludeTags() != null && !c.getExcludeTags().isEmpty();
        List<String> excludedTag = (c.getExcludeTags() != null) ? c.getExcludeTags() : Collections.emptyList();

        List<String> distinctIncludeTags = distinctIncludeTags(c.getIncludeTags());
        int includeTagCount = distinctIncludeTags.size();
        List<String> includeTags = includeTagCount == 0 ? List.of("__none__") : distinctIncludeTags;

        return gameRepository.findMatchByQualityFiltered(c.getReview(), c.getKorean(), c.getFree(),
                c.getBudgetCents(), c.getBudgetCurrency() == GamePrice.Currency.KRW, requireCoop, coopTags,
                excludeList, excludeCount, excludedCheck, excludedTag, includeTags, includeTagCount,
                c.isOnSale(), c.getCurrency() == GamePrice.Currency.KRW, c.isDeckOk(), c.isHiddenGem(),
                MatchConstants.HIDDEN_GEM_MAX_REVIEWS, MatchConstants.HIDDEN_GEM_MIN_POSITIVE, poolK);
    }

    // SQL 의 COUNT(DISTINCT ti.name) = :includeTagCount 가 중복 태그 때문에 어긋나지 않게 미리 중복과 공백을 제거한다
    private List<String> distinctIncludeTags(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        return raw.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
    }

    public List<ReviewResponseDTO> ResponseList(List<SteamAppDTO> games){
        List<Long> appIds = games.stream()
                .map(SteamAppDTO::getAppid)
                .collect(Collectors.toList());

        log.info("Looking for reviews for appIds: {}", appIds);

        List<Review> reviews = reviewRepository.findByAppidIn(appIds);

        log.info("Found {} reviews for {} games", reviews.size(), games.size());

        Map<Long, Review> reviewMap = reviews.stream()
                .collect(Collectors.toMap(Review::getAppid, review -> review));

        List<ReviewResponseDTO> reviewResponseDTOS = new ArrayList<>();
        for(SteamAppDTO dto : games){
            Review review = reviewMap.get(dto.getAppid());
            if (review != null) {
                ReviewResponseDTO responseDTO = GameMapper.convertToReviewDTO(review);
                reviewResponseDTOS.add(responseDTO);
            } else {
                reviewResponseDTOS.add(new ReviewResponseDTO());
            }
        }

        return reviewResponseDTOS;
    }

    public SteamAppDTO findGameByAppid(long appid){
        Game game = gameRepository.findByAppid(appid)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Game not found"));

        return GameMapper.convertToSteamDTO(game);
    }

    public List<String> getTags(){
        return tagService.getTags();
    }

    public List<GameSearchResponseDTO> searchNames(String prefix) {
        Pageable limit5 = PageRequest.of(0, 5);
        List<Game> gameList = gameRepository.findByNameStartingWithIgnoreCaseAndReviewCountGreaterThanEqual(
                prefix, MainPool.MIN_REVIEWS, limit5);

        List<GameSearchResponseDTO> gameName = new ArrayList<>();

        for(Game g : gameList){
            GameSearchResponseDTO dto = new GameSearchResponseDTO();
            dto.setGameName(cleanGameName(g.getName()));
            dto.setHeaderImage(g.getImageUrl());
            gameName.add(dto);
        }

        return gameName;
    }

    // 이름은 정상 UTF-8 로 저장돼 인코딩 정리가 필요 없다, 앞뒤 공백만 다듬는다
    // 과거 치환(Â®→®, Â→"" 등)은 정상 문자를 파괴하던 H2 시절 유물이라 제거함, 다시 넣지 않는다
    private static String cleanGameName(String name) {
        if (name == null) return null;
        return name.trim();
    }
}
