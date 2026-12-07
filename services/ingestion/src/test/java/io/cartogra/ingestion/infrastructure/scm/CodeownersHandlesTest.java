package io.cartogra.ingestion.infrastructure.scm;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class CodeownersHandlesTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "@halcyon/payments|payments",
            "@payments|payments",
            "[Halcyon]\\Payments|Payments",
            "Halcyon\\Payments|Payments",
            "[Platform Team]|Platform Team",
            "[Halcyon Corp]\\Platform Team|Platform Team",
            "  @halcyon/ledger  |ledger"
    })
    void reducesHandleToTeamName(String handle, String expected) {
        assertThat(CodeownersHandles.teamName(handle)).contains(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"alice@halcyon.com", "@", "@halcyon/", "[]", "   "})
    void rejectsNonTeamHandles(String handle) {
        assertThat(CodeownersHandles.teamName(handle)).isEmpty();
    }
}
