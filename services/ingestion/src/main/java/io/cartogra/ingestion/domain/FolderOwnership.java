package io.cartogra.ingestion.domain;

import io.cartogra.ingestion.infrastructure.scm.CodeownersHandles;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Finds the owners of a folder in the CODEOWNERS rules of a repository. The last rule that matches the folder
 * (or a folder above it) wins, as on GitHub. This needs the rules in file order, so {@link OwnershipMap#pathOwners()}
 * must keep its insertion order.
 */
public final class FolderOwnership {

    private FolderOwnership() {
    }

    public static OwnershipMap forFolder(String providerType, OwnershipMap repositoryOwnership, String folder) {
        String matchedPath = null;
        List<String> matchedOwners = List.of();
        for (Map.Entry<String, List<String>> rule : repositoryOwnership.pathOwners().entrySet()) {
            if (matches(rule.getKey(), folder)) {
                matchedPath = rule.getKey();
                matchedOwners = rule.getValue();
            }
        }
        if (matchedPath == null) {
            return new OwnershipMap(List.of(), Map.of());
        }
        List<String> teams = new ArrayList<>();
        for (String owner : matchedOwners) {
            if (isTeamHandle(providerType, owner)) {
                CodeownersHandles.teamName(owner).filter(team -> !teams.contains(team)).ifPresent(teams::add);
            }
        }
        return new OwnershipMap(List.copyOf(teams), Map.of(matchedPath, matchedOwners));
    }

    static boolean matches(String rulePath, String folder) {
        String pattern = rulePath.strip();
        if (pattern.endsWith("/**")) {
            pattern = pattern.substring(0, pattern.length() - 3);
        }
        while (pattern.endsWith("/") && !pattern.isEmpty()) {
            pattern = pattern.substring(0, pattern.length() - 1);
        }
        boolean anchored = pattern.startsWith("/") || pattern.contains("/");
        pattern = pattern.startsWith("/") ? pattern.substring(1) : pattern;
        if (pattern.isEmpty()) {
            return true;
        }
        String regex = toRegex(pattern);
        Pattern compiled = Pattern.compile(anchored ? regex : "(?:.*/)?" + regex);
        String candidate = folder;
        while (true) {
            if (compiled.matcher(candidate).matches()) {
                return true;
            }
            int slash = candidate.lastIndexOf('/');
            if (slash < 0) {
                return false;
            }
            candidate = candidate.substring(0, slash);
        }
    }

    private static boolean isTeamHandle(String providerType, String owner) {
        if ("github".equals(providerType)) {
            return owner.startsWith("@") && owner.contains("/");
        }
        return owner.startsWith("@") || owner.startsWith("[") || owner.contains("\\");
    }

    private static String toRegex(String pattern) {
        StringBuilder regex = new StringBuilder();
        int i = 0;
        while (i < pattern.length()) {
            char c = pattern.charAt(i);
            if (pattern.startsWith("**/", i)) {
                regex.append("(?:.*/)?");
                i += 3;
            } else if (pattern.startsWith("**", i)) {
                regex.append(".*");
                i += 2;
            } else if (c == '*') {
                regex.append("[^/]*");
                i++;
            } else if (c == '?') {
                regex.append("[^/]");
                i++;
            } else {
                regex.append(Pattern.quote(String.valueOf(c)));
                i++;
            }
        }
        return regex.toString();
    }
}
