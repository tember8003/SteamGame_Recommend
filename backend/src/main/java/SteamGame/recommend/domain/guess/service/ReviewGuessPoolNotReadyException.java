package SteamGame.recommend.domain.guess.service;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class ReviewGuessPoolNotReadyException extends ResponseStatusException {
    public ReviewGuessPoolNotReadyException() {
        super(HttpStatus.SERVICE_UNAVAILABLE, "REVIEW_GUESS_POOL_NOT_READY");
    }
}
