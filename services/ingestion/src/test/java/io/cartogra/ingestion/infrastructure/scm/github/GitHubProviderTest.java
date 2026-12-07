package io.cartogra.ingestion.infrastructure.scm.github;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import io.cartogra.ingestion.domain.OwnershipMap;
import io.cartogra.ingestion.domain.ScmConnectionConfig;
import io.cartogra.ingestion.domain.ScmRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

class GitHubProviderTest {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private ScmConnectionConfig config(String org) {
        return new ScmConnectionConfig(
                UUID.randomUUID(), UUID.randomUUID(), "github",
                Map.of("token", "test-token", "org", org,
                        "apiBaseUrl", wireMock.baseUrl()));
    }

    @Test
    void listRepositories_returnsActiveRepos() {
        wireMock.stubFor(get(urlPathEqualTo("/user/repos"))
                .willReturn(okJson("""
                        [
                          {"id": 1, "name": "payments", "full_name": "halcyon/payments", "owner": {"login": "halcyon"},
                           "default_branch": "main", "archived": false},
                          {"id": 2, "name": "legacy", "full_name": "halcyon/legacy", "owner": {"login": "halcyon"},
                           "default_branch": "master", "archived": true}
                        ]
                        """)));

        var provider = new GitHubProvider();
        List<ScmRepository> repos = provider.listRepositories(config("halcyon"));

        assertThat(repos).hasSize(2);
        assertThat(repos.get(0).name()).isEqualTo("payments");
        assertThat(repos.get(0).archived()).isFalse();
        assertThat(repos.get(1).name()).isEqualTo("legacy");
        assertThat(repos.get(1).archived()).isTrue();
    }

    @Test
    void listRepositories_keepsOnlyTheReposOfTheConfiguredOwner() {
        wireMock.stubFor(get(urlPathEqualTo("/user/repos"))
                .willReturn(okJson("""
                        [
                          {"id": 1, "name": "cartogra", "full_name": "AllanWeber/cartogra", "owner": {"login": "AllanWeber"}},
                          {"id": 2, "name": "shared", "full_name": "other-org/shared", "owner": {"login": "other-org"}}
                        ]
                        """)));

        List<ScmRepository> repos = new GitHubProvider().listRepositories(config("allanweber"));

        assertThat(repos).extracting(ScmRepository::fullPath).containsExactly("AllanWeber/cartogra");
    }

    @Test
    void listRepositories_keepsOnlyTheConfiguredRepositories() {
        wireMock.stubFor(get(urlPathEqualTo("/user/repos"))
                .willReturn(okJson("""
                        [
                          {"id": 1, "name": "Cartogra", "full_name": "allanweber/Cartogra", "owner": {"login": "allanweber"}},
                          {"id": 2, "name": "dotfiles", "full_name": "allanweber/dotfiles", "owner": {"login": "allanweber"}},
                          {"id": 3, "name": "billing", "full_name": "allanweber/billing", "owner": {"login": "allanweber"}}
                        ]
                        """)));
        var config = new ScmConnectionConfig(
                UUID.randomUUID(), UUID.randomUUID(), "github",
                Map.of("token", "test-token", "org", "allanweber", "apiBaseUrl", wireMock.baseUrl(),
                        "repositories", List.of("cartogra", " allanweber/billing ")));

        List<ScmRepository> repos = new GitHubProvider().listRepositories(config);

        assertThat(repos).extracting(ScmRepository::name).containsExactly("Cartogra", "billing");
    }

    @Test
    void listRepositories_readsAllPages() {
        String fullPage = java.util.stream.IntStream.rangeClosed(1, 100)
                .mapToObj(i -> "{\"id\": %d, \"name\": \"r%d\", \"full_name\": \"halcyon/r%d\", \"owner\": {\"login\": \"halcyon\"}}"
                        .formatted(i, i, i))
                .collect(java.util.stream.Collectors.joining(",", "[", "]"));
        wireMock.stubFor(get(urlPathEqualTo("/user/repos")).withQueryParam("page", equalTo("1"))
                .willReturn(okJson(fullPage)));
        wireMock.stubFor(get(urlPathEqualTo("/user/repos")).withQueryParam("page", equalTo("2"))
                .willReturn(okJson("""
                        [{"id": 101, "name": "last", "full_name": "halcyon/last", "owner": {"login": "halcyon"}}]
                        """)));

        List<ScmRepository> repos = new GitHubProvider().listRepositories(config("halcyon"));

        assertThat(repos).hasSize(101);
        assertThat(repos.getLast().fullPath()).isEqualTo("halcyon/last");
        wireMock.verify(2, getRequestedFor(urlPathEqualTo("/user/repos")));
    }

    @Test
    void getFileContents_returnsDecodedContent() {
        String encoded = java.util.Base64.getEncoder()
                .encodeToString("# CODEOWNERS\n* @halcyon/platform\n".getBytes());
        wireMock.stubFor(get(urlPathEqualTo("/repos/halcyon/payments/contents/CODEOWNERS"))
                .willReturn(okJson("{\"content\": \"" + encoded + "\"}")));

        var provider = new GitHubProvider();
        Optional<String> content = provider.getFileContents(config("halcyon"), "halcyon/payments", "CODEOWNERS");

        assertThat(content).isPresent();
        assertThat(content.get()).contains("@halcyon/platform");
    }

    @Test
    void getFileContents_returnsEmptyWhenNotFound() {
        wireMock.stubFor(get(urlPathEqualTo("/repos/halcyon/payments/contents/CODEOWNERS"))
                .willReturn(notFound()));

        var provider = new GitHubProvider();
        Optional<String> content = provider.getFileContents(config("halcyon"), "halcyon/payments", "CODEOWNERS");

        assertThat(content).isEmpty();
    }

    @Test
    void resolveOwnership_parsesCodeOwners() {
        String encoded = java.util.Base64.getEncoder()
                .encodeToString("* @halcyon/platform @alice alice@halcyon.com\n/src @halcyon/backend\n".getBytes());
        wireMock.stubFor(get(urlPathEqualTo("/repos/halcyon/payments/contents/CODEOWNERS"))
                .willReturn(okJson("{\"content\": \"" + encoded + "\"}")));

        var provider = new GitHubProvider();
        var repo = new ScmRepository("1", "payments", "halcyon/payments", "main", false, null, null);
        OwnershipMap map = provider.resolveOwnership(config("halcyon"), repo);

        assertThat(map.pathOwners()).containsKey("*");
        assertThat(map.pathOwners()).containsKey("/src");
        assertThat(map.pathOwners().get("*")).containsExactly("@halcyon/platform", "@alice", "alice@halcyon.com");
        assertThat(map.ownerTeams()).containsExactlyInAnyOrder("platform", "backend");
    }
}
