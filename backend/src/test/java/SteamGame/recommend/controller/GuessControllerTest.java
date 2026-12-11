package SteamGame.recommend.controller;

import SteamGame.recommend.domain.guess.dto.ReviewGuessStartResponseDTO;
import SteamGame.recommend.domain.guess.service.GuessService;
import SteamGame.recommend.domain.guess.service.ReviewGuessPoolNotReadyException;
import SteamGame.recommend.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class GuessControllerTest {
    GuessService service=mock(GuessService.class);
    final org.springframework.test.web.servlet.MockMvc mvc=MockMvcBuilders.standaloneSetup(new GuessController(service))
            .setControllerAdvice(new GlobalExceptionHandler()).build();
    @Test void startWithoutLanguageAcceptsOldBody() throws Exception {
        when(service.startGame("en")).thenReturn(new ReviewGuessStartResponseDTO("session",List.of()));
        mvc.perform(post("/api/review-guess/start").contentType("application/json").content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sessionId").value("session"));
        verify(service).startGame("en");
    }
    @Test void startPassesKorean() throws Exception {
        when(service.startGame("ko")).thenReturn(new ReviewGuessStartResponseDTO("korean",List.of()));
        mvc.perform(post("/api/review-guess/start?lang=ko")).andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionId").value("korean"));
        verify(service).startGame("ko");
    }
    @Test void unavailablePoolKeepsCodeInHttpBody() throws Exception {
        when(service.startGame("en")).thenThrow(new ReviewGuessPoolNotReadyException());
        mvc.perform(post("/api/review-guess/start")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("REVIEW_GUESS_POOL_NOT_READY"));
    }
}
