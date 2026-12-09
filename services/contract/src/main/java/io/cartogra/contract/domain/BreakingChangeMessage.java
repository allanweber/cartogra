package io.cartogra.contract.domain;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * The raw parts of one breaking check or one rule test, rendered as one text for each channel. Each value from
 * outside the code is cut to a maximum length, then escaped for the channel.
 */
public record BreakingChangeMessage(
        String serviceName,
        boolean test,
        String baselineVersion,
        List<CompatibilityChange> changes,
        List<Consumer> consumers,
        @Nullable UUID contractId,
        String baseUrl
) {

    static final int MAX_VALUE_LENGTH = 200;
    static final int MAX_CHANGES = 20;
    static final int MAX_CONSUMERS = 20;
    static final int MAX_TEXT_LENGTH = 3500;
    private static final String ELLIPSIS = "…";
    private static final String TEAMS_SPECIAL = "\\*_[]()#`<>";

    public static BreakingChangeMessage render(String serviceName, @Nullable UUID contractId, CheckResult result,
                                               String baseUrl) {
        return new BreakingChangeMessage(serviceName, false, String.valueOf(result.baselineVersion()),
                result.changes(), result.affectedConsumers(), contractId, baseUrl);
    }

    public static BreakingChangeMessage test(String serviceName, @Nullable UUID contractId, String baseUrl) {
        return new BreakingChangeMessage(serviceName, true, "n/a", List.of(), List.of(), contractId, baseUrl);
    }

    public String slackText() {
        return build(BreakingChangeMessage::escapeSlack);
    }

    public String teamsText() {
        return build(BreakingChangeMessage::escapeTeams);
    }

    public String emailText() {
        return build(UnaryOperator.identity());
    }

    private String build(UnaryOperator<String> escape) {
        StringBuilder body = new StringBuilder();
        if (test) {
            body.append("[TEST] ");
        }
        body.append("BREAKING contract change for ").append(value(serviceName, escape)).append('\n');
        body.append("Baseline version: ").append(value(baselineVersion, escape)).append('\n');
        appendChanges(body, escape);
        appendConsumers(body, escape);
        String link = linkLine();
        int bodyLimit = Math.max(0, MAX_TEXT_LENGTH - link.length());
        return cutText(body.toString(), bodyLimit) + link;
    }

    private void appendChanges(StringBuilder body, UnaryOperator<String> escape) {
        if (test) {
            body.append("Changes: none\n");
            return;
        }
        body.append("Changes: ").append(changes.size()).append('\n');
        changes.stream().limit(MAX_CHANGES).forEach(change -> {
            body.append("- ").append(value(change.rule().id(), escape)).append(": ")
                    .append(value(change.message(), escape));
            String path = value(change.path(), escape);
            String location = change.method() == null ? path : value(change.method(), escape) + " " + path;
            body.append(" at ").append(location);
            if (change.location() != null) {
                body.append(' ').append(value(change.location(), escape));
            }
            body.append('\n');
        });
        if (changes.size() > MAX_CHANGES) {
            body.append(ELLIPSIS).append(" and ").append(changes.size() - MAX_CHANGES).append(" more\n");
        }
    }

    private void appendConsumers(StringBuilder body, UnaryOperator<String> escape) {
        body.append("Affected Consumers: ").append(consumers.size()).append('\n');
        if (consumers.isEmpty()) {
            return;
        }
        List<String> names = consumers.stream().limit(MAX_CONSUMERS)
                .map(consumer -> value(consumer.serviceName() == null
                        ? consumer.serviceId().toString() : consumer.serviceName(), escape))
                .toList();
        body.append(String.join(", ", names));
        if (consumers.size() > MAX_CONSUMERS) {
            body.append(", ").append(ELLIPSIS).append(" and ").append(consumers.size() - MAX_CONSUMERS)
                    .append(" more");
        }
        body.append('\n');
    }

    private String linkLine() {
        StringBuilder link = new StringBuilder("Contract: ").append(baseUrl).append("/contracts");
        if (contractId != null) {
            link.append('/').append(contractId);
        }
        return link.toString();
    }

    private static String value(String raw, UnaryOperator<String> escape) {
        String cut = raw.length() > MAX_VALUE_LENGTH
                ? raw.substring(0, MAX_VALUE_LENGTH) + ELLIPSIS : raw;
        return escape.apply(cut);
    }

    private static String cutText(String body, int limit) {
        if (body.length() <= limit) {
            return body;
        }
        String cut = body.substring(0, Math.max(0, limit - ELLIPSIS.length() - 1));
        if (!cut.isEmpty() && Character.isHighSurrogate(cut.charAt(cut.length() - 1))) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + ELLIPSIS + "\n";
    }

    static String escapeSlack(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static String escapeTeams(String value) {
        StringBuilder out = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (TEAMS_SPECIAL.indexOf(c) >= 0) {
                out.append('\\');
            }
            out.append(c);
        }
        return out.toString();
    }
}
