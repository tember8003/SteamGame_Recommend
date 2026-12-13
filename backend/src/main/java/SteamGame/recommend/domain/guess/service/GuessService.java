package SteamGame.recommend.domain.guess.service;

import SteamGame.recommend.domain.game.entity.Game;
import SteamGame.recommend.domain.guess.repository.ReviewQuizRepository;
import SteamGame.recommend.domain.guess.repository.ReviewQuizRepository.Candidate;
import SteamGame.recommend.domain.game.repository.GameRepository;
import SteamGame.recommend.domain.recommendation.service.InMemoryCacheService;
import SteamGame.recommend.domain.tag.repository.TagRepository;
import SteamGame.recommend.domain.guess.dto.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class GuessService {

    private final GameRepository gameRepository;
    private final ReviewQuizRepository quizRepository;
    private final TagRepository tagRepository;
    private final InMemoryCacheService cacheService;

    private static final int TOTAL_ROUNDS = 7;
    private static final int MIN_REVIEW_COUNT = 3500;
    private static final Duration SESSION_TTL = Duration.ofHours(2);
    private static final String SESSION_KEY_PREFIX = "review_guess:";

    public GuessService(GameRepository gameRepository,
                        ReviewQuizRepository quizRepository,
                        TagRepository tagRepository,
                        InMemoryCacheService cacheService) {
        this.gameRepository = gameRepository;
        this.quizRepository = quizRepository;
        this.tagRepository = tagRepository;
        this.cacheService = cacheService;
    }

    @Transactional(readOnly = true)
    public ReviewGuessStartResponseDTO startGame(String lang) {
        log.info("Starting review guess game");

        List<ReviewGuessRoundDTO> rounds = generateGameRounds("ko".equals(lang));

        if (rounds.size() < TOTAL_ROUNDS) {
            throw new ReviewGuessPoolNotReadyException();
        }

        String sessionId = UUID.randomUUID().toString();
        ReviewGuessSession session = new ReviewGuessSession(
                sessionId,
                rounds,
                new ArrayList<>(),
                false,
                0
        );

        saveSession(session);

        // Remove correct answer ID when sending to client
        List<ReviewGuessRoundDTO> clientRounds = rounds.stream()
                .map(this::sanitizeRoundForClient)
                .collect(Collectors.toList());

        return new ReviewGuessStartResponseDTO(sessionId, clientRounds);
    }

    @Transactional(readOnly = true)
    public ReviewGuessAnswerResponseDTO submitAnswer(String sessionId, int roundIndex, Long selectedGameId) {
        ReviewGuessSession session = getSession(sessionId);

        if (session == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Game session not found");
        }

        if (roundIndex < 0 || roundIndex >= session.getRounds().size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid round index");
        }

        if (session.getUserAnswers().size() != roundIndex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid round sequence");
        }

        ReviewGuessRoundDTO round = session.getRounds().get(roundIndex);
        boolean isCorrect = selectedGameId.equals(round.getCorrectAnswerId());

        // Save answer
        session.getUserAnswers().add(selectedGameId);

        if (isCorrect) {
            session.setCurrentScore(session.getCurrentScore() + 1);
        }

        // Check if game is completed
        boolean gameCompleted = session.getUserAnswers().size() == TOTAL_ROUNDS;
        session.setCompleted(gameCompleted);

        saveSession(session);

        // Find correct game name
        String correctGameName = round.getGameOptions().stream()
                .filter(game -> game.getAppid().equals(round.getCorrectAnswerId()))
                .map(ReviewGuessGameDTO::getName)
                .findFirst()
                .orElse("Unknown");

        return new ReviewGuessAnswerResponseDTO(
                isCorrect,
                gameCompleted,
                gameCompleted ? -1 : roundIndex + 1,
                round.getCorrectAnswerId(),
                correctGameName,
                session.getCurrentScore()
        );
    }

    public ReviewGuessResultDTO getGameResult(String sessionId) {
        ReviewGuessSession session = getSession(sessionId);

        if (session == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Game session not found");
        }

        if (!session.isCompleted()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Game not completed yet");
        }

        // Generate round-by-round results
        List<ReviewGuessRoundResultDTO> roundResults = new ArrayList<>();
        for (int i = 0; i < session.getRounds().size(); i++) {
            ReviewGuessRoundDTO round = session.getRounds().get(i);
            Long userAnswer = session.getUserAnswers().get(i);

            String selectedGameName = round.getGameOptions().stream()
                    .filter(game -> game.getAppid().equals(userAnswer))
                    .map(ReviewGuessGameDTO::getName)
                    .findFirst()
                    .orElse("Unknown");

            String correctGameName = round.getGameOptions().stream()
                    .filter(game -> game.getAppid().equals(round.getCorrectAnswerId()))
                    .map(ReviewGuessGameDTO::getName)
                    .findFirst()
                    .orElse("Unknown");

            roundResults.add(new ReviewGuessRoundResultDTO(
                    i,
                    userAnswer.equals(round.getCorrectAnswerId()),
                    userAnswer,
                    selectedGameName,
                    round.getCorrectAnswerId(),
                    correctGameName
            ));
        }

        int correctAnswers = session.getCurrentScore();
        double accuracy = (double) correctAnswers / TOTAL_ROUNDS * 100;
        String grade = calculateGrade(accuracy);

        return new ReviewGuessResultDTO(
                sessionId,
                correctAnswers,
                TOTAL_ROUNDS,
                accuracy,
                roundResults,
                grade
        );
    }

    public ReviewGuessStatusDTO getGameStatus(String sessionId) {
        ReviewGuessSession session = getSession(sessionId);

        if (session == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Game session not found");
        }

        return new ReviewGuessStatusDTO(
                sessionId,
                session.getUserAnswers().size(),
                TOTAL_ROUNDS,
                session.isCompleted(),
                session.getCurrentScore()
        );
    }

    // 승인된 스냅샷만 사용해 원본 리뷰가 우회 출제되지 않게 한다
    private List<ReviewGuessRoundDTO> generateGameRounds(boolean korean) {
        List<ReviewGuessRoundDTO> rounds = new ArrayList<>();
        Set<Long> usedGameIds = new HashSet<>();
        List<Candidate> candidates = quizRepository.findApprovedCandidates();
        Set<Long> candidateIds = candidates.stream().map(c -> c.game().getAppid()).collect(Collectors.toSet());
        for (Candidate candidate : candidates) {
            Game correctGame = candidate.game();
            if (usedGameIds.contains(correctGame.getAppid())) continue;
            List<Game> similarGames = selectSimilarGames(correctGame, usedGameIds, candidateIds);
            if (similarGames.size() < 2) continue;
            List<ReviewGuessGameDTO> options = new ArrayList<>();
            options.add(convertToGameDTO(correctGame));
            similarGames.forEach(game -> options.add(convertToGameDTO(game)));
            Collections.shuffle(options);
            rounds.add(new ReviewGuessRoundDTO(rounds.size(),
                    korean ? candidate.positiveTextKo() : candidate.positiveText(),
                    korean ? candidate.negativeTextKo() : candidate.negativeText(),
                    options, correctGame.getAppid(), korean,
                    korean ? candidate.positiveText() : null,
                    korean ? candidate.negativeText() : null));
            options.forEach(game -> usedGameIds.add(game.getAppid()));
            if (rounds.size() == TOTAL_ROUNDS) break;
        }
        return rounds;
    }

    // Select games with similar tags
    // 보기에도 이미지가 필요하므로 이미지 없는 게임은 거른다
    private List<Game> selectSimilarGames(Game correctGame, Set<Long> usedGameIds, Set<Long> candidateIds) {
        List<String> correctGameTags = tagRepository.findTagNamesByAppIds(List.of(correctGame.getAppid()));

        List<Game> pool;
        if (correctGameTags.isEmpty()) {
            // If no tags, select randomly
            pool = gameRepository.findRandomGamesWithoutTags(MIN_REVIEW_COUNT, null, null);
        } else {
            // Find similar games based on tags (use up to 3 tags)
            List<String> tagsToUse = correctGameTags.stream()
                    .limit(3)
                    .collect(Collectors.toList());
            pool = gameRepository.findRandomGameByTags(
                    tagsToUse,
                    Math.min(tagsToUse.size(), 2), // Minimum 2 tags match
                    MIN_REVIEW_COUNT,
                    null,
                    null,
                    false,
                    Collections.emptyList()
            );
        }

        Set<Long> optionIds = new HashSet<>();
        return pool.stream()
                .filter(game -> !usedGameIds.contains(game.getAppid())
                        && !game.getAppid().equals(correctGame.getAppid())
                        && !isBlank(game.getImageUrl())
                        && !isBlank(game.getName())
                        && optionIds.add(game.getAppid()))
                // 작은 승인 풀의 정답을 오답으로 먼저 소모하지 않도록 다른 게임을 우선한다
                .sorted(Comparator.comparing(game -> candidateIds.contains(game.getAppid())))
                .limit(2)
                .collect(Collectors.toList());
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private ReviewGuessGameDTO convertToGameDTO(Game game) {
        return new ReviewGuessGameDTO(
                game.getAppid(),
                game.getName(),
                game.getImageUrl(),
                game.getDescription()
        );
    }

    // Remove correct answer ID for client
    private ReviewGuessRoundDTO sanitizeRoundForClient(ReviewGuessRoundDTO round) {
        ReviewGuessRoundDTO clientRound = new ReviewGuessRoundDTO();
        clientRound.setRoundIndex(round.getRoundIndex());
        clientRound.setPositiveReview(round.getPositiveReview());
        clientRound.setNegativeReview(round.getNegativeReview());
        clientRound.setGameOptions(round.getGameOptions());
        clientRound.setMachineTranslated(round.isMachineTranslated());
        clientRound.setPositiveReviewOriginal(round.getPositiveReviewOriginal());
        clientRound.setNegativeReviewOriginal(round.getNegativeReviewOriginal());
        // Do not set correctAnswerId
        return clientRound;
    }

    private String calculateGrade(double accuracy) {
        if (accuracy >= 90) return "S";
        if (accuracy >= 80) return "A";
        if (accuracy >= 70) return "B";
        if (accuracy >= 60) return "C";
        return "D";
    }

    // Redis session save/load
    private void saveSession(ReviewGuessSession session) {
        String key = SESSION_KEY_PREFIX + session.getSessionId();
        cacheService.setObject(key, session, SESSION_TTL);
    }

    private ReviewGuessSession getSession(String sessionId) {
        String key = SESSION_KEY_PREFIX + sessionId;
        return cacheService.getObject(key, ReviewGuessSession.class).orElse(null);
    }
}
