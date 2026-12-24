package SteamGame.recommend.domain.recommendation.similar;

import SteamGame.recommend.domain.game.entity.Game;
import SteamGame.recommend.domain.game.mapper.GameMapper;
import SteamGame.recommend.domain.game.repository.GameRepository;
import SteamGame.recommend.domain.impression.entity.ImpressionSource;
import SteamGame.recommend.domain.recommendation.dto.IndiePickDTO;
import SteamGame.recommend.domain.recommendation.dto.SteamAppDTO;
import SteamGame.recommend.infra.embedding.IndieHit;
import SteamGame.recommend.infra.embedding.TextEmbeddingRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

// 비슷한 게임 추천 아래에 붙일 리뷰 3~49개 인디 게임을 bge-m3 벡터로 고름, 실패해도 기존 결과를 막지 않음
@Slf4j
@Component
public class IndieSlotRecommender {

    private final TextEmbeddingRepository textEmbeddingRepository;
    private final GameRepository gameRepository;
    private final RecommendProperties props;
    private final Random random;

    @Autowired
    public IndieSlotRecommender(TextEmbeddingRepository textEmbeddingRepository,
                                GameRepository gameRepository,
                                RecommendProperties props) {
        this(textEmbeddingRepository, gameRepository, props, new Random());
    }

    IndieSlotRecommender(TextEmbeddingRepository textEmbeddingRepository,
                         GameRepository gameRepository,
                         RecommendProperties props,
                         Random random) {
        this.textEmbeddingRepository = textEmbeddingRepository;
        this.gameRepository = gameRepository;
        this.props = props;
        this.random = random;
    }

    // 후보 상위 K개 중 무작위로 N개를 뽑아 돌려줌, 어떤 오류도 밖으로 던지지 않고 빈 목록으로 끝냄
    public List<IndiePickDTO> recommend(long seedAppid, Boolean korean, Boolean free, Set<Long> exclude) {
        if (!props.isIndieSlotEnabled()) {
            return List.of();
        }
        try {
            String seedVec = textEmbeddingRepository.findEmbeddingText(seedAppid);
            if (seedVec == null) {
                return List.of();
            }
            Set<Long> safeExclude = (exclude == null) ? Set.of() : exclude;
            List<IndieHit> hits = textEmbeddingRepository.findIndieNearest(
                    seedVec, korean, free, safeExclude,
                    props.getIndieMinPositive(), props.getIndiePoolK(), props.getIndieTimeoutMs());
            if (hits.isEmpty()) {
                return List.of();
            }

            List<IndieHit> shuffled = new ArrayList<>(hits);
            Collections.shuffle(shuffled, random);
            int limit = Math.min(Math.max(0, props.getIndieSize()), shuffled.size());
            if (limit == 0) {
                return List.of();
            }
            List<IndieHit> chosen = shuffled.subList(0, limit);
            List<Long> appids = chosen.stream().map(IndieHit::appid).toList();
            Map<Long, Game> byAppid = gameRepository.findByAppidIn(appids).stream()
                    .collect(Collectors.toMap(Game::getAppid, Function.identity(), (a, b) -> a));

            List<IndiePickDTO> result = new ArrayList<>(chosen.size());
            for (IndieHit hit : chosen) {
                Game game = byAppid.get(hit.appid());
                if (game == null) {
                    continue;
                }
                SteamAppDTO dto = GameMapper.convertToSteamDTO(game);
                dto.setSource(ImpressionSource.INDIE);
                result.add(new IndiePickDTO(dto, hit.totalReviews(), hit.positivePercentage()));
            }
            return result;
        } catch (Exception e) {
            log.warn("indie slot failed for seedAppid={}: {}", seedAppid, e.getClass().getSimpleName());
            return List.of();
        }
    }
}
