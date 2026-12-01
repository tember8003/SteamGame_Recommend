package SteamGame.recommend.controller;

import SteamGame.recommend.domain.ops.ClientErrorService;
import SteamGame.recommend.domain.ops.dto.ClientErrorRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 브라우저의 스크립트 오류와 CSP 위반을 받는다, 프론트가 페이지당 몇 건만 보내고 IP 당 요청 제한도 걸려 있다
@Tag(name = "client-errors", description = "Browser error reports")
@RestController
@RequestMapping("/api/client-errors")
public class ClientErrorController {

    private final ClientErrorService service;

    public ClientErrorController(ClientErrorService service) {
        this.service = service;
    }

    @Operation(summary = "Record a browser error")
    @PostMapping
    public ResponseEntity<Void> record(@Valid @RequestBody ClientErrorRequest request) {
        service.record(request.kind(), request.page(), request.message());
        return ResponseEntity.accepted().build();
    }
}
