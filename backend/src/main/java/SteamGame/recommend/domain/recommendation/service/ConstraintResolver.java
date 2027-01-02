package SteamGame.recommend.domain.recommendation.service;

import SteamGame.recommend.domain.game.GamePrice;
import SteamGame.recommend.domain.ops.AiOutcome;
import SteamGame.recommend.domain.ops.AiUsageRecorder;
import SteamGame.recommend.domain.ops.OpsRepository;
import SteamGame.recommend.domain.recommendation.dto.MatchRequestDTO;
import SteamGame.recommend.domain.recommendation.dto.ParsedConstraints;
import SteamGame.recommend.domain.recommendation.dto.RecommendationCriteria;
import SteamGame.recommend.infra.api.GeminiConstraintService;
import SteamGame.recommend.infra.utils.EncryptUtils;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

// 폼 값과 자연어 파싱 결과를 하나의 결정적 제약으로 합친다, 폼 값이 항상 자연어보다 우선함
@Service
public class ConstraintResolver {

    // MatchRequestDTO.budgetUsd 의 @Max 와 같은 값
    static final int MAX_BUDGET_USD = 100_000;

    private final GeminiConstraintService parser;
    private final CacheService cache;
    private final ObjectMapper objectMapper;
    private final AiUsageRecorder usage;

    public ConstraintResolver(GeminiConstraintService parser, CacheService cache, ObjectMapper objectMapper) {
        this(parser, cache, objectMapper, AiUsageRecorder.NOOP);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ConstraintResolver(GeminiConstraintService parser, CacheService cache, ObjectMapper objectMapper,
                              AiUsageRecorder usage) {
        this.parser = parser;
        this.cache = cache;
        this.objectMapper = objectMapper;
        this.usage = usage;
    }

    public RecommendationCriteria resolve(MatchRequestDTO req) {
        ParsedConstraints parsed = null;
        boolean nlParseFailed = false;

        String rawText = req.getRawText();
        // rawText 가 비어 있으면 파서를 호출하지 않음
        if (rawText != null && !rawText.isBlank()) {
            String hash = null;
            try {
                hash = EncryptUtils.sha256(rawText);
                String cached = cache.getCachedConstraints(hash);
                if (cached != null) {
                    parsed = objectMapper.readValue(cached, ParsedConstraints.class);
                }
            } catch (Exception e) {
                // 해시,캐시 조회,역직렬화 중 어떤 실패든 미스로 취급해 파서로 자가치유함
                parsed = null;
            }
            // 캐시 적중이면 AI 를 부르지 않는다, 적중률을 AI 사용량 화면에서 보려고 남김
            usage.record(OpsRepository.CACHE_PROVIDER, "constraints", parsed != null ? AiOutcome.CACHE_HIT : AiOutcome.CACHE_MISS, 0);
            if (parsed == null) {
                parsed = parser.parseConstraints(rawText);
                if (parsed == null) {
                    nlParseFailed = true;
                } else if (hash != null && !isEmpty(parsed)) {
                    // 전 필드 빈 파싱 결과는 캐시하지 않음, 일시적 추출 실패가 TTL 동안 박혀 반복 서빙되는 오염을 막음
                    try {
                        cache.cacheConstraints(hash, objectMapper.writeValueAsString(parsed));
                    } catch (Exception e) {
                        // 캐시 저장 실패는 조용히 무시함, 파싱 결과 사용에는 지장 없음
                    }
                }
            }
        }

        Integer players = req.getPlayers() != null ? req.getPlayers() : parsedPlayers(parsed);
        // 원화 화면에서 원화 예산을 적었으면 원화 칸과 견주고, 아니면 폼이나 자연어의 달러 예산을 달러 칸과 견줌
        GamePrice.Currency currency = "KRW".equals(req.getCurrency()) ? GamePrice.Currency.KRW : GamePrice.Currency.USD;
        Integer budgetCents;
        GamePrice.Currency budgetCurrency;
        if (currency == GamePrice.Currency.KRW && req.getBudgetKrw() != null) {
            budgetCents = req.getBudgetKrw() * 100;
            budgetCurrency = GamePrice.Currency.KRW;
        } else {
            Integer budgetUsd = req.getBudgetUsd() != null ? req.getBudgetUsd() : parsedBudgetUsd(parsed);
            budgetCents = budgetUsd != null ? budgetUsd * 100 : null;
            budgetCurrency = GamePrice.Currency.USD;
        }

        String moodText = combineMoodText(req.getMoodTags(), parsedMoodText(parsed));
        // 파싱이 실패하거나 전 필드가 비어 있을 때는 원문을 분위기로 써서 무관한 인기 풀로 떨어지는 일을 막는다
        if (moodText.isBlank() && rawText != null && !rawText.isBlank() && (nlParseFailed || isEmpty(parsed))) {
            moodText = rawText.trim();
        }
        List<String> excludeTags = combineExcludeTags(req.getExcludeTags(), parsedExcludeTags(parsed));
        List<String> includeTags = resolveIncludeTags(parsedIncludeTags(parsed), excludeTags);

        return RecommendationCriteria.builder()
                .players(players)
                .budgetCents(budgetCents)
                .budgetCurrency(budgetCurrency)
                .currency(currency)
                .onSale(Boolean.TRUE.equals(req.getOnSale()))
                .deckOk(Boolean.TRUE.equals(req.getDeckOk()))
                .hiddenGem(Boolean.TRUE.equals(req.getHiddenGem()))
                .moodText(moodText)
                .includeTags(includeTags)
                .excludeTags(excludeTags)
                .review(req.getReview())
                .korean(req.getKorean())
                .free(req.getFree())
                .excludeAppids(req.getExcludeAppids())
                .nlParseFailed(nlParseFailed)
                .build();
    }

    // moodTags 가 null 이면 빈 문자열로 취급하고 파싱된 moodText 와 공백으로 이어붙인 뒤 trim 함
    private String combineMoodText(List<String> moodTags, String parsedMoodText) {
        String formMood = (moodTags == null || moodTags.isEmpty()) ? "" : String.join(" ", moodTags);
        String nlMood = parsedMoodText == null ? "" : parsedMoodText;
        return (formMood + " " + nlMood).trim();
    }

    // 폼과 파싱 결과의 제외 태그를 순서를 보존한 합집합으로 만듦
    private List<String> combineExcludeTags(List<String> formTags, List<String> parsedTags) {
        LinkedHashSet<String> merged = new LinkedHashSet<>();
        if (formTags != null) {
            merged.addAll(formTags);
        }
        if (parsedTags != null) {
            merged.addAll(parsedTags);
        }
        return new ArrayList<>(merged);
    }

    // 포함 태그와 제외 태그가 겹치면 안전을 위해 제외를 우선해 포함 목록에서 뺀다
    private List<String> resolveIncludeTags(List<String> parsedTags, List<String> excludeTags) {
        if (parsedTags == null || parsedTags.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> kept = new LinkedHashSet<>(parsedTags);
        if (excludeTags != null) {
            kept.removeAll(excludeTags);
        }
        return new ArrayList<>(kept);
    }

    private Integer parsedPlayers(ParsedConstraints parsed) {
        return parsed == null ? null : parsed.players();
    }

    // 파서가 준 달러 예산도 폼과 같은 범위만 받음, 터무니없는 값은 센트로 바꿀 때 int 가 넘쳐 결과가 0개가 되므로 버림
    private Integer parsedBudgetUsd(ParsedConstraints parsed) {
        if (parsed == null || parsed.budgetUsd() == null) {
            return null;
        }
        int usd = parsed.budgetUsd();
        return usd >= 0 && usd <= MAX_BUDGET_USD ? usd : null;
    }

    private String parsedMoodText(ParsedConstraints parsed) {
        return parsed == null ? null : parsed.moodText();
    }

    private List<String> parsedIncludeTags(ParsedConstraints parsed) {
        return parsed == null ? null : parsed.includeTags();
    }

    private List<String> parsedExcludeTags(ParsedConstraints parsed) {
        return parsed == null ? null : parsed.excludeTags();
    }

    // 모든 필드가 비면 추출이 사실상 실패한 것으로 보고 캐시에서 제외한다, 일시적 실패가 캐시에 박히는 것을 막는 목적임
    private boolean isEmpty(ParsedConstraints p) {
        return p == null
                || (p.players() == null
                && p.budgetUsd() == null
                && p.needsCoop() == null
                && (p.moodText() == null || p.moodText().isBlank())
                && (p.includeTags() == null || p.includeTags().isEmpty())
                && (p.excludeTags() == null || p.excludeTags().isEmpty()));
    }
}
