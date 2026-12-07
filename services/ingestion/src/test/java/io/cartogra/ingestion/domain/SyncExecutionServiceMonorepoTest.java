package io.cartogra.ingestion.domain;

import io.cartogra.common.event.SyncCommandPayload;
import io.cartogra.ingestion.infrastructure.k8s.CredentialEncryptor;
import io.cartogra.ingestion.infrastructure.kafka.OwnershipResolvedProducer;
import io.cartogra.ingestion.infrastructure.kafka.ServiceChangedProducer;
import io.cartogra.ingestion.infrastructure.kafka.SpecDiscoveredProducer;
import io.cartogra.ingestion.infrastructure.kafka.SyncResultProducer;
import io.cartogra.ingestion.infrastructure.scm.ScmProvider;
import io.cartogra.ingestion.repository.ScmConnectionRepository;
import io.cartogra.ingestion.repository.SyncJobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SyncExecutionServiceMonorepoTest {

    private static final UUID TENANT = UUID.randomUUID();
    private static final UUID CONNECTION = UUID.randomUUID();
    private static final ScmRepository PLATFORM = new ScmRepository(
            "1", "platform", "halcyon/platform", "main", false, null, "https://github.com/halcyon/platform");
    private static final ScmRepository PLAIN = new ScmRepository(
            "2", "plain", "halcyon/plain", "main", false, null, "https://github.com/halcyon/plain");

    @Mock ScmProvider provider;
    @Mock SyncJobRepository syncJobRepository;
    @Mock ScmConnectionRepository scmConnectionRepository;
    @Mock SyncResultProducer resultProducer;
    @Mock OwnershipResolvedProducer ownershipProducer;
    @Mock TechStackDetector techStackDetector;
    @Mock ServiceChangedProducer serviceChangedProducer;
    @Mock CredentialEncryptor credentialEncryptor;
    @Mock IngestionAuditRecorder auditRecorder;
    @Mock SpecPathService specPathService;
    @Mock MonorepoServiceService monorepoServiceService;
    @Mock SpecDiscoverer specDiscoverer;
    @Mock SpecDiscoveredProducer specDiscoveredProducer;

    SyncExecutionService service;

    @BeforeEach
    void setUp() {
        when(provider.providerType()).thenReturn("github");
        service = new SyncExecutionService(List.of(provider), syncJobRepository, scmConnectionRepository,
                resultProducer, ownershipProducer, techStackDetector, serviceChangedProducer, credentialEncryptor,
                new ObjectMapper(), auditRecorder, specPathService, monorepoServiceService, specDiscoverer,
                specDiscoveredProducer);
        Instant now = Instant.now();
        when(scmConnectionRepository.findById(TENANT, CONNECTION)).thenReturn(Optional.of(new ScmConnection(
                CONNECTION, TENANT, "github", "{}", false, 15, null, null, null, null, false, now, now, null)));
        when(syncJobRepository.findRunningForConnection(TENANT, CONNECTION)).thenReturn(Optional.empty());
        when(syncJobRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(provider.listRepositories(any())).thenReturn(List.of(PLATFORM, PLAIN));
        when(provider.getLastCommit(any(), any())).thenReturn(Optional.empty());
        when(specPathService.probeOrder(TENANT)).thenReturn(List.of("openapi.yaml"));
        when(techStackDetector.detect(any(), any(), any())).thenReturn(List.of("go"));
        when(techStackDetector.detect(any(), any(), any(), any())).thenReturn(List.of("java"));
        when(specDiscoverer.discover(any(), any(), any(), anyList())).thenReturn(Optional.empty());
        Map<String, List<String>> rules = new LinkedHashMap<>();
        rules.put("/services/registry/", List.of("@halcyon/core"));
        when(provider.resolveOwnership(any(), any())).thenReturn(new OwnershipMap(List.of(), rules));
    }

    @Test
    void aRepositoryWithRowsEmitsOneServiceOwnerAndSpecPerFolderAndNoneForTheRepository() {
        when(monorepoServiceService.byRepository(TENANT)).thenReturn(Map.of("halcyon/platform", List.of(
                new MonorepoService("halcyon/platform", "services/registry", "registry", "docs/api/registry.yaml"),
                new MonorepoService("halcyon/platform", "frontend", "web", null))));
        SpecFile spec = new SpecFile("docs/api/registry.yaml", "openapi: 3.0.3");
        when(specDiscoverer.discover(any(), any(), eq(PLATFORM), eq(List.of("docs/api/registry.yaml"))))
                .thenReturn(Optional.of(spec));

        service.execute(new SyncCommandPayload(CONNECTION, TENANT, "github"));

        ArgumentCaptor<ServiceDiscoveredPayload> discovered = ArgumentCaptor.forClass(ServiceDiscoveredPayload.class);
        verify(serviceChangedProducer, org.mockito.Mockito.times(3)).publishDiscovered(discovered.capture());
        List<ServiceDiscoveredPayload> platformEvents = discovered.getAllValues().stream()
                .filter(p -> p.externalId().startsWith("halcyon/platform")).toList();
        assertThat(platformEvents).extracting(ServiceDiscoveredPayload::externalId)
                .containsExactly("halcyon/platform#services/registry", "halcyon/platform#frontend");
        assertThat(platformEvents).extracting(ServiceDiscoveredPayload::name).containsExactly("registry", "web");
        assertThat(platformEvents.getFirst().techStack()).containsExactly("java");
        assertThat(platformEvents.getFirst().repositoryUrl()).isEqualTo("https://github.com/halcyon/platform");
        assertThat(discovered.getAllValues()).extracting(ServiceDiscoveredPayload::externalId)
                .contains("halcyon/plain").doesNotContain("halcyon/platform");
        verify(techStackDetector).detect(eq(provider), any(), eq(PLATFORM), eq("services/registry"));

        verify(specDiscoveredProducer).publish(TENANT, CONNECTION, "halcyon/platform#services/registry", spec);
        verify(specDiscoveredProducer, never()).publish(any(), any(), eq("halcyon/platform#frontend"), any());
        verify(specDiscoverer).discover(any(), any(), eq(PLATFORM), eq(List.of("frontend/openapi.yaml")));

        ArgumentCaptor<OwnershipMap> owners = ArgumentCaptor.forClass(OwnershipMap.class);
        verify(ownershipProducer).publish(eq(TENANT), eq(CONNECTION), eq("halcyon/platform#services/registry"),
                owners.capture());
        assertThat(owners.getValue().ownerTeams()).containsExactly("core");
        verify(ownershipProducer).publish(eq(TENANT), eq(CONNECTION), eq("halcyon/platform#frontend"), any(OwnershipMap.class));
        verify(ownershipProducer).publish(eq(TENANT), eq(CONNECTION), eq(PLAIN), any(OwnershipMap.class));
        verify(ownershipProducer, never()).publish(any(), any(), eq(PLATFORM), any(OwnershipMap.class));
    }

    @Test
    void theRowsAreReadOnceForTheWholeSync() {
        when(monorepoServiceService.byRepository(TENANT)).thenReturn(Map.of());

        service.execute(new SyncCommandPayload(CONNECTION, TENANT, "github"));

        verify(monorepoServiceService, org.mockito.Mockito.times(1)).byRepository(TENANT);
        verify(serviceChangedProducer, org.mockito.Mockito.times(2)).publishDiscovered(any());
        verify(ownershipProducer).publish(eq(TENANT), eq(CONNECTION), eq(PLATFORM), any(OwnershipMap.class));
    }
}
