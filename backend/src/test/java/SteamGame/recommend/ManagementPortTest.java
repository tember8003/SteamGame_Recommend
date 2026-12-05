package SteamGame.recommend;

import SteamGame.recommend.support.PostgresTestBase;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.web.reactive.function.client.WebClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "management.server.port=0")
// 다른 테스트와 공유하지 않는 컨텍스트라 캐시에 남기면 DB 연결만 차지해 뒤 테스트가 too many clients 로 깨진다
@DirtiesContext
class ManagementPortTest extends PostgresTestBase {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @LocalServerPort
    int serverPort;

    @LocalManagementPort
    int managementPort;

    @Autowired
    WebClient.Builder webClientBuilder;

    @Test
    void publicPort_keepsHealth_andHidesOtherActuatorEndpoints() throws Exception {
        assertThat(managementPort).isNotEqualTo(serverPort);

        HttpResponse<String> health = get(serverPort, "/actuator/health");
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.body()).isEqualTo("{\"status\":\"UP\"}");

        assertThat(get(serverPort, "/actuator/prometheus").statusCode()).isEqualTo(404);
        assertThat(get(serverPort, "/actuator/env").statusCode()).isEqualTo(404);
    }

    @Test
    void managementPort_exposesPrometheus_withHistogramAndApplicationTag() throws Exception {
        get(serverPort, "/actuator/health");

        String body = scrapeUntil(b -> b.contains("http_server_requests_seconds_bucket"));
        assertThat(body).contains("http_server_requests_seconds_bucket");
        assertThat(body).contains("application=\"playalike\"");
    }

    @Test
    void unknownPaths_doNotCreateNewUriLabels() throws Exception {
        List<String> ids = IntStream.range(0, 3).mapToObj(i -> UUID.randomUUID().toString()).toList();
        for (String id : ids) {
            get(serverPort, "/api/nope-" + id);
        }

        // 요청이 실제로 기록된 뒤에 봐야 UUID 가 없다는 결과가 의미 있다
        String body = scrapeUntil(b -> b.lines()
                .anyMatch(l -> l.startsWith("http_server_requests_seconds_count") && l.contains("status=\"404\"")));
        assertThat(body.lines()
                .anyMatch(l -> l.startsWith("http_server_requests_seconds_count") && l.contains("status=\"404\"")))
                .isTrue();
        ids.forEach(id -> assertThat(body).doesNotContain(id));
    }

    @Test
    void clientMetrics_doNotLeakQueryParams() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setHeader("Content-Type", "application/json").setBody("{}"));
            server.start();
            int p = server.getPort();

            webClientBuilder.build()
                    .get()
                    .uri(b -> b.scheme("http").host("localhost").port(p).path("/x")
                            .queryParam("key", "SECRETKEY")
                            .queryParam("steamid", "76561198000001234")
                            .build())
                    .retrieve()
                    .bodyToMono(String.class)
                    .block();
        }

        // 외부 API p95 패널이 histogram_quantile 로 bucket 을 읽으므로 이름만이 아니라 bucket 까지 확인한다
        String body = scrapeUntil(b -> b.contains("http_client_requests_seconds_bucket"));
        assertThat(body).contains("http_client_requests_seconds_bucket");
        assertThat(body).doesNotContain("SECRETKEY");
        assertThat(body).doesNotContain("76561198000001234");
    }

    @Test
    void managementPort_isNotRateLimited() throws Exception {
        // 404 도 429 가 아니므로 200 까지 확인해야 실제로 긁기가 된 것이다
        for (int i = 0; i < 40; i++) {
            assertThat(get(managementPort, "/actuator/prometheus").statusCode()).isEqualTo(200);
        }
    }

    private HttpResponse<String> get(int port, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    // 지표는 응답을 보낸 직후에 기록될 수 있어 잠깐 기다리며 다시 긁는다
    private String scrapeUntil(Predicate<String> ready) throws Exception {
        String body = "";
        for (int i = 0; i < 20; i++) {
            HttpResponse<String> response = get(managementPort, "/actuator/prometheus");
            assertThat(response.statusCode()).isEqualTo(200);
            body = response.body();
            if (ready.test(body)) {
                return body;
            }
            Thread.sleep(100);
        }
        return body;
    }
}
