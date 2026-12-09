package io.cartogra.contract.domain;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class BreakingChangeMessageTest {

    private static final String BASE = "https://example.test";

    private static CompatibilityChange change(String path, String message) {
        return new CompatibilityChange(CompatibilityRule.PATH_REMOVED, CompatibilityChange.Direction.OPERATION,
                null, path, null, message);
    }

    private static CheckResult result(List<CompatibilityChange> changes, List<Consumer> consumers) {
        return new CheckResult(true, 7, changes, consumers);
    }

    @Test
    void rendersServiceChangesConsumersAndLink() {
        UUID contractId = UUID.randomUUID();
        List<CompatibilityChange> changes = List.of(
                change("/orders", "Path /orders was removed"),
                new CompatibilityChange(CompatibilityRule.REQUEST_FIELD_REQUIRED_ADDED,
                        CompatibilityChange.Direction.REQUEST, "POST", "/orders", "requestBody.currency",
                        "Request field currency became required"));
        List<Consumer> consumers = IntStream.range(0, 12)
                .mapToObj(i -> new Consumer(UUID.randomUUID(), "consumer-" + i, List.of("declared"), List.of("http")))
                .toList();

        String text = BreakingChangeMessage.render("ledger-service", contractId, result(changes, consumers), BASE)
                .emailText();

        assertThat(text).contains("BREAKING contract change for ledger-service");
        assertThat(text).contains("Baseline version: 7");
        assertThat(text).contains("Path /orders was removed");
        assertThat(text).contains("Request field currency became required");
        assertThat(text).contains("path-removed", "request-field-required-added");
        assertThat(text).contains("Affected Consumers: 12");
        consumers.forEach(consumer -> assertThat(text).contains(consumer.serviceName()));
        assertThat(text).contains(BASE + "/contracts/" + contractId);
    }

    @Test
    void slackMarkupIsLiteral() {
        String name = "<!channel> & <https://evil|Open>";

        String text = BreakingChangeMessage.render(name, UUID.randomUUID(), result(List.of(), List.of()), BASE)
                .slackText();

        assertThat(text).contains("&lt;!channel&gt; &amp; &lt;https://evil|Open&gt;");
        assertThat(text).doesNotContain("<");
    }

    @Test
    void teamsMarkupIsLiteralAndLinkIsNotEscaped() {
        UUID contractId = UUID.randomUUID();
        String text = BreakingChangeMessage.render("svc", contractId,
                result(List.of(change("/a/[x](https://evil)/*b*", "removed")), List.of()), BASE).teamsText();

        assertThat(text).contains("/a/\\[x\\]\\(https://evil\\)/\\*b\\*");
        String linkLine = text.substring(text.lastIndexOf("Contract: "));
        assertThat(linkLine).isEqualTo("Contract: " + BASE + "/contracts/" + contractId).doesNotContain("\\");
    }

    @Test
    void emailTextIsRaw() {
        String name = "<!channel> & <https://evil|Open>";

        String text = BreakingChangeMessage.render(name, null, result(List.of(), List.of()), BASE).emailText();

        assertThat(text).contains("for " + name + "\n");
    }

    @Test
    void longValueIsCutTo200CharactersWithEllipsis() {
        String text = BreakingChangeMessage.render("a".repeat(500), null, result(List.of(), List.of()), BASE)
                .emailText();

        assertThat(text).contains("for " + "a".repeat(200) + "…\n");
        assertThat(text).doesNotContain("a".repeat(201));
    }

    @Test
    void moreThan20ChangesListsTwentyAndTheRest() {
        List<CompatibilityChange> changes = IntStream.range(0, 35)
                .mapToObj(i -> change("/p" + i, "m" + i)).toList();

        String text = BreakingChangeMessage.render("svc", null, result(changes, List.of()), BASE).slackText();

        assertThat(text.lines().filter(line -> line.startsWith("- "))).hasSize(20);
        assertThat(text).contains("… and 15 more");
    }

    @Test
    void moreThan20ConsumersListsTwentyAndTheRest() {
        List<Consumer> consumers = IntStream.range(0, 25)
                .mapToObj(i -> new Consumer(UUID.randomUUID(), "c" + i, List.of(), List.of())).toList();

        String text = BreakingChangeMessage.render("svc", null, result(List.of(), consumers), BASE).emailText();

        assertThat(text).contains("Affected Consumers: 25").contains("c19").doesNotContain("c20,")
                .contains("… and 5 more");
    }

    @Test
    void fullTextIsCutTo3500AndEndsWithTheLink() {
        List<CompatibilityChange> changes = IntStream.range(0, 20)
                .mapToObj(i -> change("/" + "p".repeat(199), "m".repeat(200))).toList();
        UUID contractId = UUID.randomUUID();
        BreakingChangeMessage message = BreakingChangeMessage.render("svc", contractId,
                result(changes, List.of()), BASE);
        String link = "Contract: " + BASE + "/contracts/" + contractId;

        for (String text : List.of(message.slackText(), message.teamsText(), message.emailText())) {
            assertThat(text.length()).isLessThanOrEqualTo(3500);
            assertThat(text).endsWith(link);
        }
    }

    @Test
    void baseUrlBuildsTheLinkAndTheJavaCodeHasNoProductionHost() throws Exception {
        UUID contractId = UUID.randomUUID();
        String text = BreakingChangeMessage.test("svc", contractId, "https://example.test").emailText();

        assertThat(text).endsWith("https://example.test/contracts/" + contractId);
        try (var files = java.nio.file.Files.walk(java.nio.file.Path.of("src/main/java"))) {
            assertThat(files.filter(java.nio.file.Files::isRegularFile)
                    .filter(file -> {
                        try {
                            return java.nio.file.Files.readString(file).contains("cartogra.dev");
                        } catch (java.io.IOException e) {
                            throw new java.io.UncheckedIOException(e);
                        }
                    })).isEmpty();
        }
    }
}
