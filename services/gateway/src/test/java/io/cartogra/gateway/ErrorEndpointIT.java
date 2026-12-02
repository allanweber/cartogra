package io.cartogra.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ErrorEndpointIT extends AbstractGatewayIT {

    @LocalServerPort
    private int port;

    @Test
    void directUnauthenticatedGetOfErrorGivesOnlyTheEnvelope() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/error")).GET().build(),
            HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("X-Trace-Id")).isPresent();
        assertThat(response.body()).contains("\"error\"", "UNAUTHORIZED", "\"traceId\"");
        assertThat(response.body()).doesNotContain("\"data\"");
    }
}
