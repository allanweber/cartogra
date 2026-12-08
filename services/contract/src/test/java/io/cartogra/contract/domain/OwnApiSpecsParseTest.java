package io.cartogra.contract.domain;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThatCode;

/** Spec discovery rejects a spec that SpecParser rejects, so Cartogra then shows no contract for that service. */
class OwnApiSpecsParseTest {

    private static final Path SPECS = Path.of(System.getProperty("user.dir")).resolve("../../docs/api").normalize();

    @ParameterizedTest
    @ValueSource(strings = {"gateway", "registry", "topology", "contract", "ingestion"})
    void theSpecOfTheServiceParses(String service) throws IOException {
        String spec = Files.readString(SPECS.resolve(service + ".openapi.yaml"));

        assertThatCode(() -> new SpecParser().parse(spec)).doesNotThrowAnyException();
    }
}
