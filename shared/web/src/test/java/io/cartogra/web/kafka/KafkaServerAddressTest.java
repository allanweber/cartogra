package io.cartogra.web.kafka;

import io.micrometer.common.KeyValue;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.micrometer.KafkaRecordReceiverContext;
import org.springframework.kafka.support.micrometer.KafkaRecordSenderContext;

import static org.assertj.core.api.Assertions.assertThat;

class KafkaServerAddressTest {

    private static KeyValue serverAddress(Iterable<KeyValue> keyValues) {
        for (KeyValue keyValue : keyValues) {
            if ("server.address".equals(keyValue.getKey())) {
                return keyValue;
            }
        }
        return null;
    }

    @Test
    void producerSpanCarriesTheFirstBootstrapHost() {
        var convention = new ServerAddressTemplateObservationConvention("kafka:9092,other:9092");
        var context = new KafkaRecordSenderContext(new ProducerRecord<>("t1", "k", "v"), "tpl", () -> "cluster");

        assertThat(serverAddress(convention.getLowCardinalityKeyValues(context)).getValue()).isEqualTo("kafka");
    }

    @Test
    void consumerSpanCarriesTheFirstBootstrapHostAndTheTopic() {
        var convention = new DestinationNameListenerObservationConvention("kafka.cartogra.svc:9092");
        var context = new KafkaRecordReceiverContext(new ConsumerRecord<>("t1", 0, 0L, "k", "v"), "listener", () -> "cluster");

        var keyValues = convention.getLowCardinalityKeyValues(context);

        assertThat(serverAddress(keyValues).getValue()).isEqualTo("kafka.cartogra.svc");
        assertThat(keyValues.stream().anyMatch(kv -> kv.getKey().equals("messaging.destination.name")
                && kv.getValue().equals("t1"))).isTrue();
    }

    @Test
    void hostKeepsTheConfiguredNameAndDropsSchemeAndPort() {
        assertThat(BootstrapHost.firstOf("PLAINTEXT://kafka-0.kafka-headless:9092,b:1")).isEqualTo("kafka-0.kafka-headless");
        assertThat(BootstrapHost.firstOf("[::1]:9092")).isEqualTo("::1");
        assertThat(BootstrapHost.firstOf("kafka")).isEqualTo("kafka");
        assertThat(BootstrapHost.firstOf(" ")).isNull();
        assertThat(BootstrapHost.firstOf(null)).isNull();
    }
}
