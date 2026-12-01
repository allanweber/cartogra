package io.cartogra.topology.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class SpanLinkPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class);

    @Test
    void defaultTtlIsTwentyFourHours() {
        runner.run(context -> assertThat(context.getBean(SpanLinkProperties.class).ttl())
                .isEqualTo(Duration.ofHours(24)));
    }

    @Test
    void applicationYmlDefaultIsTwentyFourHours() {
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(Config.class)
                .run(context -> {
                    SpanLinkProperties properties = context.getBean(SpanLinkProperties.class);
                    assertThat(properties.ttl()).isEqualTo(Duration.ofHours(24));
                    assertThat(properties.messagingTtl()).isEqualTo(Duration.ofHours(24));
                });
    }

    @EnableConfigurationProperties(SpanLinkProperties.class)
    static class Config {
    }
}
