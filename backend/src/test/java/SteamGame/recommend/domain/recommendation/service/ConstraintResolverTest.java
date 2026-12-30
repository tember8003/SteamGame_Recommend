package SteamGame.recommend.domain.recommendation.service;

import SteamGame.recommend.domain.game.GamePrice;
import SteamGame.recommend.domain.recommendation.dto.MatchRequestDTO;
import SteamGame.recommend.domain.recommendation.dto.ParsedConstraints;
import SteamGame.recommend.domain.recommendation.dto.RecommendationCriteria;
import SteamGame.recommend.infra.api.GeminiConstraintService;
import SteamGame.recommend.infra.utils.EncryptUtils;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ConstraintResolverTest {

    GeminiConstraintService parser = mock(GeminiConstraintService.class);
    CacheService cache = mock(CacheService.class);
    ObjectMapper objectMapper = new ObjectMapper();
    ConstraintResolver resolver = new ConstraintResolver(parser, cache, objectMapper);

    @BeforeEach
    void setUp() {
        // 기존 테스트들은 캐시 미스를 가정하고 파서 경로를 그대로 탄다
        when(cache.getCachedConstraints(any())).thenReturn(null);
    }

    @Test
    void formWinsOverNaturalLanguage() {
        when(parser.parseConstraints(any())).thenReturn(
                new ParsedConstraints(3, 50, true, "느긋한", List.of("Gore")));
        MatchRequestDTO req = new MatchRequestDTO();
        req.setRawText("아무 문장");
        req.setPlayers(4);
        req.setBudgetUsd(20);
        req.setExcludeTags(List.of("Horror"));

        RecommendationCriteria c = resolver.resolve(req);

        assertThat(c.getPlayers()).isEqualTo(4);
        assertThat(c.getBudgetCents()).isEqualTo(2000);
        assertThat(c.getExcludeTags()).contains("Horror", "Gore");
        assertThat(c.isNlParseFailed()).isFalse();
    }

    @Test
    void blankRawTextSkipsParser() {
        MatchRequestDTO req = new MatchRequestDTO();
        req.setPlayers(2);

        resolver.resolve(req);

        verifyNoInteractions(parser);
    }

    @Test
    void parserFailureSetsFlagAndFallsBackRawTextToMoodText() {
        when(parser.parseConstraints(any())).thenReturn(null);
        MatchRequestDTO req = new MatchRequestDTO();
        req.setRawText("2.5D 기반의 편안한 게임");
        req.setBudgetUsd(10);

        RecommendationCriteria c = resolver.resolve(req);

        assertThat(c.isNlParseFailed()).isTrue();
        assertThat(c.getBudgetCents()).isEqualTo(1000);
        assertThat(c.getMoodText()).isEqualTo("2.5D 기반의 편안한 게임");
        assertThat(c.hasMood()).isTrue();
    }

    @Test
    void emptyRequestIsEmptyCriteria() {
        RecommendationCriteria c = resolver.resolve(new MatchRequestDTO());

        assertThat(c.isEmpty()).isTrue();
    }

    @Test
    void moodTextCombinesFormTagsAndParsedMood() {
        when(parser.parseConstraints(any())).thenReturn(
                new ParsedConstraints(null, null, null, "느긋한 분위기", null));
        MatchRequestDTO req = new MatchRequestDTO();
        req.setRawText("문장");
        req.setMoodTags(List.of("코옵", "캐주얼"));

        RecommendationCriteria c = resolver.resolve(req);

        assertThat(c.getMoodText()).isEqualTo("코옵 캐주얼 느긋한 분위기");
        assertThat(c.hasMood()).isTrue();
    }

    @Test
    void cachedRawTextSkipsParser() {
        // 캐시가 직렬화된 ParsedConstraints 를 돌려주면 parser 를 부르지 않는다
        when(cache.getCachedConstraints(any())).thenReturn("{\"players\":3,\"budgetUsd\":null,\"needsCoop\":true,\"moodText\":null,\"excludeTags\":[]}");
        MatchRequestDTO req = new MatchRequestDTO();
        req.setRawText("친구랑 협동");

        RecommendationCriteria c = resolver.resolve(req);

        assertThat(c.getPlayers()).isEqualTo(3);
        verifyNoInteractions(parser);
    }

    @Test
    void legacyCacheEntryWithSessionLengthStillReads() {
        // 세션 길이를 빼기 전에 저장된 캐시 값에는 sessionLength 가 남아 있다, 운영 매퍼처럼 모르는 필드를 무시하면 파서를 다시 부르지 않는다
        ObjectMapper lenient = JsonMapper.builder()
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        ConstraintResolver lenientResolver = new ConstraintResolver(parser, cache, lenient);
        when(cache.getCachedConstraints(any())).thenReturn("{\"players\":3,\"budgetUsd\":null,\"sessionLength\":\"SHORT\",\"needsCoop\":true,\"moodText\":null,\"excludeTags\":[]}");
        MatchRequestDTO req = new MatchRequestDTO();
        req.setRawText("친구랑 협동");

        RecommendationCriteria c = lenientResolver.resolve(req);

        assertThat(c.getPlayers()).isEqualTo(3);
        verifyNoInteractions(parser);
    }

    @Test
    void cacheMissCallsParserThenStores() {
        when(cache.getCachedConstraints(any())).thenReturn(null);
        when(parser.parseConstraints(any())).thenReturn(new ParsedConstraints(2, null, true, null, List.of()));
        MatchRequestDTO req = new MatchRequestDTO();
        req.setRawText("협동");

        resolver.resolve(req);

        verify(cache).cacheConstraints(eq(EncryptUtils.sha256("협동")), anyString());
    }

    @Test
    void corruptCacheEntrySelfHeals() {
        // 손상된 캐시 값(깨진 JSON)은 미스로 취급되어 parser 를 호출하고 정상 결과로 재저장한다
        when(cache.getCachedConstraints(any())).thenReturn("not-json{{");
        when(parser.parseConstraints(any())).thenReturn(new ParsedConstraints(2, null, true, null, List.of()));
        MatchRequestDTO req = new MatchRequestDTO();
        req.setRawText("협동");

        resolver.resolve(req);

        verify(parser).parseConstraints(any());
        verify(cache).cacheConstraints(any(), any());
    }

    @Test
    void parseFailureNotCached() {
        when(cache.getCachedConstraints(any())).thenReturn(null);
        when(parser.parseConstraints(any())).thenReturn(null);
        MatchRequestDTO req = new MatchRequestDTO();
        req.setRawText("협동");

        RecommendationCriteria c = resolver.resolve(req);

        assertThat(c.isNlParseFailed()).isTrue();
        verify(cache, never()).cacheConstraints(any(), any());
    }

    @Test
    void emptyParseNotCached() {
        // 전 필드 빈 파싱 결과는 캐시하지 않고, 인기 풀로 떨어지지 않도록 원문을 분위기 검색으로 넘긴다
        when(cache.getCachedConstraints(any())).thenReturn(null);
        when(parser.parseConstraints(any())).thenReturn(
                new ParsedConstraints(null, null, null, null, List.of()));
        MatchRequestDTO req = new MatchRequestDTO();
        req.setRawText("그냥 재밌는 거 추천");

        RecommendationCriteria c = resolver.resolve(req);

        assertThat(c.isNlParseFailed()).isFalse();
        assertThat(c.getMoodText()).isEqualTo("그냥 재밌는 거 추천");
        verify(cache, never()).cacheConstraints(any(), any());
    }

    @Test
    void parsedConstraintsWithPlayersOnlyDoesNotFallbackRawTextToMoodText() {
        // 인원이나 예산처럼 다른 조건을 정상 추출한 경우엔 분위기 없음이 의도라 원문으로 덮지 않는다
        when(cache.getCachedConstraints(any())).thenReturn(null);
        when(parser.parseConstraints(any())).thenReturn(
                new ParsedConstraints(3, 20, true, null, List.of(), List.of("Horror")));
        MatchRequestDTO req = new MatchRequestDTO();
        req.setRawText("친구 3명이랑 20달러 이하 협동, 호러 빼줘");

        RecommendationCriteria c = resolver.resolve(req);

        assertThat(c.hasMood()).isFalse();
        assertThat(c.getPlayers()).isEqualTo(3);
    }

    @Test
    void includeTagsTransferredAndExcludeWinsOnConflict() {
        when(cache.getCachedConstraints(any())).thenReturn(null);
        when(parser.parseConstraints(any())).thenReturn(
                new ParsedConstraints(null, null, null, "편안한", List.of("2.5D", "Horror"), List.of()));
        MatchRequestDTO req = new MatchRequestDTO();
        req.setRawText("2.5D 편안한 게임");
        req.setExcludeTags(List.of("Horror"));

        RecommendationCriteria c = resolver.resolve(req);

        assertThat(c.getIncludeTags()).containsExactly("2.5D");
        assertThat(c.getExcludeTags()).containsExactly("Horror");
        assertThat(c.hasIncludeTags()).isTrue();
    }

    @Test
    void parsedOnlyIncludeTagsIsCachedAndNotEmpty() {
        when(cache.getCachedConstraints(any())).thenReturn(null);
        when(parser.parseConstraints(any())).thenReturn(
                new ParsedConstraints(null, null, null, null, List.of("2.5D"), List.of()));
        MatchRequestDTO req = new MatchRequestDTO();
        req.setRawText("2.5D 게임 추천");

        RecommendationCriteria c = resolver.resolve(req);

        assertThat(c.isEmpty()).isFalse();
        assertThat(c.hasMood()).isFalse();
        assertThat(c.getIncludeTags()).containsExactly("2.5D");
        verify(cache).cacheConstraints(eq(EncryptUtils.sha256("2.5D 게임 추천")), anyString());
    }
    // 원화 화면에서 원화 예산을 적으면 원화 칸과 견주고, 추가 필터 세 개도 조건으로 옮긴다
    @Test
    void krwFormBudget_comparesKrwColumn_andCarriesFilters() {
        MatchRequestDTO req = new MatchRequestDTO();
        req.setCurrency("KRW");
        req.setBudgetKrw(20000);
        req.setOnSale(true);
        req.setDeckOk(true);
        req.setHiddenGem(true);

        RecommendationCriteria c = resolver.resolve(req);

        assertThat(c.getBudgetCents()).isEqualTo(2_000_000);
        assertThat(c.getBudgetCurrency()).isEqualTo(GamePrice.Currency.KRW);
        assertThat(c.getCurrency()).isEqualTo(GamePrice.Currency.KRW);
        assertThat(c.isOnSale()).isTrue();
        assertThat(c.isDeckOk()).isTrue();
        assertThat(c.isHiddenGem()).isTrue();
    }

    // 자연어 파서는 예산을 달러로 주므로 원화 화면이라도 달러 칸과 견준다
    @Test
    void parsedBudgetOnKrwScreen_staysUsd() {
        when(cache.getCachedConstraints(any())).thenReturn(null);
        when(parser.parseConstraints(any())).thenReturn(new ParsedConstraints(null, 15, null, null, List.of()));
        MatchRequestDTO req = new MatchRequestDTO();
        req.setCurrency("KRW");
        req.setRawText("2만원 이하");

        RecommendationCriteria c = resolver.resolve(req);

        assertThat(c.getBudgetCents()).isEqualTo(1500);
        assertThat(c.getBudgetCurrency()).isEqualTo(GamePrice.Currency.USD);
        assertThat(c.getCurrency()).isEqualTo(GamePrice.Currency.KRW);
    }

    // 통화를 안 보내는 예전 화면은 달러 그대로, 필터는 모두 꺼진다
    @Test
    void noCurrency_defaultsToUsd_withFiltersOff() {
        MatchRequestDTO req = new MatchRequestDTO();
        req.setBudgetUsd(20);
        req.setBudgetKrw(99999);

        RecommendationCriteria c = resolver.resolve(req);

        assertThat(c.getBudgetCents()).isEqualTo(2000);
        assertThat(c.getBudgetCurrency()).isEqualTo(GamePrice.Currency.USD);
        assertThat(c.getCurrency()).isEqualTo(GamePrice.Currency.USD);
        assertThat(c.isOnSale()).isFalse();
        assertThat(c.isDeckOk()).isFalse();
        assertThat(c.isHiddenGem()).isFalse();
    }
}
