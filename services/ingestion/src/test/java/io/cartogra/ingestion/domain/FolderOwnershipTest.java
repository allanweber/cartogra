package io.cartogra.ingestion.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FolderOwnershipTest {

    private static OwnershipMap rules(Object... pathAndOwners) {
        Map<String, List<String>> map = new LinkedHashMap<>();
        for (int i = 0; i < pathAndOwners.length; i += 2) {
            map.put((String) pathAndOwners[i], List.of(((String) pathAndOwners[i + 1]).split(" ")));
        }
        return new OwnershipMap(List.of(), map);
    }

    @ParameterizedTest
    @CsvSource({
            "/services/registry/, services/registry, true",
            "/services/registry, services/registry, true",
            "services/registry/, services/registry, true",
            "/services/registry/**, services/registry, true",
            "/services/, services/registry, true",
            "/services/*, services/registry, true",
            "*, frontend, true",
            "frontend, frontend, true",
            "frontend/, apps/frontend, true",
            "/frontend, apps/frontend, false",
            "/services/registry/src/, services/registry, false",
            "*.java, services/registry, false",
            "/services/reg, services/registry, false",
            "docs/**, services/registry, false"
    })
    void matchesAFolderLikeGitHub(String rule, String folder, boolean expected) {
        assertThat(FolderOwnership.matches(rule, folder)).isEqualTo(expected);
    }

    @Test
    void theLastMatchingRuleWins() {
        OwnershipMap result = FolderOwnership.forFolder("github",
                rules("*", "@halcyon/platform", "/services/", "@halcyon/backend", "/services/registry/", "@halcyon/core",
                        "/frontend/", "@halcyon/web"),
                "services/registry");

        assertThat(result.ownerTeams()).containsExactly("core");
        assertThat(result.pathOwners()).containsOnlyKeys("/services/registry/");
    }

    @Test
    void aLaterBroaderRuleOverridesAnEarlierSpecificOne() {
        OwnershipMap result = FolderOwnership.forFolder("github",
                rules("/services/registry/", "@halcyon/core", "/services/", "@halcyon/backend"), "services/registry");

        assertThat(result.ownerTeams()).containsExactly("backend");
    }

    @Test
    void userAndEmailOwnersAreNotTeamsOnGitHub() {
        OwnershipMap result = FolderOwnership.forFolder("github",
                rules("/frontend/", "@alice bob@halcyon.io @halcyon/web"), "frontend");

        assertThat(result.ownerTeams()).containsExactly("web");
    }

    @Test
    void azureDevOpsTeamHandlesAreKept() {
        OwnershipMap result = FolderOwnership.forFolder("azuredevops",
                rules("/frontend/", "[Project]\\Web bob@halcyon.io"), "frontend");

        assertThat(result.ownerTeams()).containsExactly("Web");
    }

    @Test
    void aFolderWithNoMatchingRuleHasNoOwner() {
        OwnershipMap result = FolderOwnership.forFolder("github", rules("/other/", "@halcyon/x"), "frontend");

        assertThat(result.ownerTeams()).isEmpty();
        assertThat(result.pathOwners()).isEmpty();
    }
}
