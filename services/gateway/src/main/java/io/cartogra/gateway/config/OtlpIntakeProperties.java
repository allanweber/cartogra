package io.cartogra.gateway.config;

import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * The limits of the trusted OTLP intake. The byte limits protect the memory of the gateway, which is the same
 * process as the login and the UI API.
 *
 * @param maxBodyBytes the largest body on the wire (before decompression)
 * @param maxDecodedBytes the largest body after decompression
 * @param maxSpans the largest number of spans in one request
 * @param maxConcurrent the number of intake requests that the gateway decodes at the same time
 * @param sendTimeout the time to wait for the Kafka ack of one request
 * @param recordMaxBytes a Kafka record is closed when its JSON passes this size
 * @param maxAttributes the largest number of attributes in one request, also the attributes that are dropped
 * @param maxConcurrentPerTenant the number of intake requests of one tenant that the gateway decodes at the
 *        same time, so that one tenant cannot take all of {@code maxConcurrent}
 * @param readTimeout the longest time to receive the body of one request
 */
@ConfigurationProperties(prefix = "gateway.otlp")
@Validated
public record OtlpIntakeProperties(
    @DefaultValue("4194304") @Positive int maxBodyBytes,
    @DefaultValue("8388608") @Positive int maxDecodedBytes,
    @DefaultValue("5000") @Positive int maxSpans,
    @DefaultValue("4") @Positive int maxConcurrent,
    @DefaultValue("10s") Duration sendTimeout,
    @DefaultValue("524288") @Positive int recordMaxBytes,
    @DefaultValue("250000") @Positive int maxAttributes,
    @DefaultValue("2") @Positive int maxConcurrentPerTenant,
    @DefaultValue("10s") Duration readTimeout
) {
}
