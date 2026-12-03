package io.cartogra.gateway.api;

import io.cartogra.gateway.AbstractGatewayIT;
import io.cartogra.gateway.domain.WaitlistService;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs against a real servlet container, because the rate limit filter is not reproduced by MockMvc. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.waitlist.notify-to=owner@example.org",
    "app.waitlist.joins-per-minute-per-ip=2"
})
class WaitlistIT extends AbstractGatewayIT {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    void featuresReportTheWaitlistAndAJoinIsAcceptedWithoutAuth() throws Exception {
        HttpResponse<String> features = HTTP.send(HttpRequest.newBuilder(uri("/api/auth/features")).GET().build(),
            HttpResponse.BodyHandlers.ofString());
        assertThat(features.body()).contains("\"waitlistEnabled\":true");

        HttpResponse<String> invalid = join("{\"email\":\"not-an-email\"}");
        assertThat(invalid.statusCode()).isEqualTo(400);
        assertThat(invalid.headers().firstValue("X-Trace-Id")).isPresent();

        assertThat(join("{\"email\":\"ana@example.com\"}").statusCode()).isEqualTo(202);
        HttpResponse<String> limited = join("{\"email\":\"bo@example.com\"}");
        assertThat(limited.statusCode()).isEqualTo(429);
        assertThat(limited.body()).contains("RATE_LIMITED");
        assertThat(limited.headers().firstValue("Retry-After")).contains("60");
        assertThat(meterRegistry.counter(WaitlistService.JOINS_METRIC, "outcome", "rate_limited").count())
            .isEqualTo(1);
    }

    private HttpResponse<String> join(String json) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(uri("/api/auth/waitlist"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }
}
