package io.cartogra.contract.infrastructure.slack;

import io.cartogra.contract.domain.DeliveryAttempt;
import io.cartogra.contract.domain.NotificationRule;
import io.cartogra.contract.repository.DeliveryAttemptRepository;
import io.cartogra.web.client.TraceparentRequestInterceptor;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Sends one simple text payload to a Slack or Teams webhook, with the shared retry policy. */
@Component
public class WebhookNotificationSender implements WebhookSender {

    private static final Logger log = LoggerFactory.getLogger(WebhookNotificationSender.class);

    private final DeliveryAttemptRepository logRepository;
    private final RestClient restClient;

    public WebhookNotificationSender(DeliveryAttemptRepository logRepository,
                                     TraceparentRequestInterceptor traceparentInterceptor,
                                     PinnedDnsResolver dnsResolver) {
        this.logRepository = logRepository;
        var connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
                .setDnsResolver(dnsResolver)
                .setDefaultConnectionConfig(ConnectionConfig.custom()
                        .setConnectTimeout(Timeout.ofSeconds(3))
                        .setSocketTimeout(Timeout.ofSeconds(5))
                        .build())
                .build();
        var httpClient = HttpClients.custom()
                .setConnectionManager(connectionManager)
                .setDefaultRequestConfig(RequestConfig.custom()
                        .setResponseTimeout(Timeout.ofSeconds(5))
                        .build())
                .disableRedirectHandling()
                .disableAutomaticRetries()
                .build();
        var factory = new HttpComponentsClientHttpRequestFactory(httpClient);
        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .requestInterceptor(traceparentInterceptor)
                .build();
    }

    @Override
    public List<DeliveryAttempt> send(UUID tenantId, UUID ruleId, @Nullable UUID checkId, String channel,
                                      String webhookUrl, String text) {
        String hint = NotificationRule.maskWebhook(webhookUrl);
        List<DeliveryAttempt> rows = new ArrayList<>();
        for (int attempt = 1; attempt <= DeliveryAttempt.MAX_ATTEMPTS; attempt++) {
            int waitMs = waitFor(attempt);
            if (waitMs > 0 && !wait(waitMs)) {
                return rows;
            }
            DeliveryAttempt pending = new DeliveryAttempt(UUID.randomUUID(), tenantId, ruleId, checkId, attempt,
                    channel, hint, waitMs, null, null, DeliveryAttempt.PENDING, Instant.now(), null);
            logRepository.insertPending(pending);
            try {
                requireValidUrl(webhookUrl);
                int status = restClient.post()
                        .uri(webhookUrl)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("text", text))
                        .exchange((request, response) -> response.getStatusCode().value());
                boolean sent = status >= 200 && status < 300;
                boolean retryable = status == 429 || status >= 500;
                String outcome = sent ? DeliveryAttempt.SENT : DeliveryAttempt.FAILED;
                String errorCode = sent ? null : "HTTP_" + status;
                Instant finishedAt = Instant.now();
                logRepository.finish(tenantId, pending.id(), status, errorCode, outcome, finishedAt);
                rows.add(pending.markFinished(status, errorCode, outcome, finishedAt));
                if (retryable) {
                    log.warn("Webhook delivery attempt {} failed with status {} for rule {} on {}",
                            attempt, status, ruleId, channel);
                } else {
                    return rows;
                }
            } catch (BlockedDestinationException e) {
                rows.add(finishFailed(tenantId, pending, "BLOCKED_DESTINATION"));
                log.warn("Webhook destination blocked for rule {} on {}: {}", ruleId, channel, e.getMessage());
                return rows;
            } catch (RestClientException e) {
                BlockedDestinationException blocked = findBlocked(e);
                if (blocked != null) {
                    rows.add(finishFailed(tenantId, pending, "BLOCKED_DESTINATION"));
                    log.warn("Webhook destination blocked for rule {} on {}: {}", ruleId, channel,
                            blocked.getMessage());
                    return rows;
                }
                rows.add(finishFailed(tenantId, pending, "NETWORK_ERROR"));
                log.warn("Webhook delivery attempt {} failed with a network error for rule {} on {}",
                        attempt, ruleId, channel);
            } catch (RuntimeException e) {
                BlockedDestinationException blocked = findBlocked(e);
                if (blocked != null) {
                    rows.add(finishFailed(tenantId, pending, "BLOCKED_DESTINATION"));
                    log.warn("Webhook destination blocked for rule {} on {}: {}", ruleId, channel,
                            blocked.getMessage());
                    return rows;
                }
                rows.add(finishFailed(tenantId, pending, "INTERNAL_ERROR"));
                log.error("Webhook delivery attempt {} failed with an internal error for rule {} on {}",
                        attempt, ruleId, channel, e);
                return rows;
            }
        }
        return rows;
    }

    private DeliveryAttempt finishFailed(UUID tenantId, DeliveryAttempt pending, String errorCode) {
        Instant finishedAt = Instant.now();
        logRepository.finish(tenantId, pending.id(), null, errorCode, DeliveryAttempt.FAILED, finishedAt);
        return pending.markFinished(null, errorCode, DeliveryAttempt.FAILED, finishedAt);
    }

    private static void requireValidUrl(String webhookUrl) {
        URI uri;
        try {
            uri = new URI(webhookUrl);
        } catch (URISyntaxException _) {
            throw new BlockedDestinationException("Webhook URL is not valid");
        }
        if (uri.getHost() == null) {
            throw new BlockedDestinationException("Webhook URL has no host");
        }
    }

    private static BlockedDestinationException findBlocked(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof BlockedDestinationException blocked) {
                return blocked;
            }
        }
        return null;
    }

    static int waitFor(int attempt) {
        return switch (attempt) {
            case 1 -> DeliveryAttempt.FIRST_WAIT_MS;
            case 2 -> DeliveryAttempt.SECOND_WAIT_MS;
            default -> DeliveryAttempt.THIRD_WAIT_MS;
        };
    }

    private static boolean wait(int waitMs) {
        try {
            Thread.sleep(waitMs);
            return true;
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
