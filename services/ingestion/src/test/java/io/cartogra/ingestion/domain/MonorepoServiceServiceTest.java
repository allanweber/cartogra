package io.cartogra.ingestion.domain;

import io.cartogra.common.audit.AuditEvent;
import io.cartogra.common.audit.AuditKind;
import io.cartogra.common.identity.Actor;
import io.cartogra.ingestion.api.dto.MonorepoServiceDto;
import io.cartogra.ingestion.api.dto.MonorepoServicesRequest;
import io.cartogra.ingestion.domain.exception.InvalidMonorepoServicesException;
import io.cartogra.ingestion.repository.MonorepoServiceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MonorepoServiceServiceTest {

    private static final UUID TENANT = UUID.randomUUID();
    private static final Actor ADMIN = Actor.admin(UUID.randomUUID());

    @Mock
    MonorepoServiceRepository repository;

    List<AuditEvent> audits;
    MonorepoServiceService service;

    @BeforeEach
    void setUp() {
        audits = new ArrayList<>();
        service = new MonorepoServiceService(repository, new IngestionAuditRecorder(audits::add, new ObjectMapper()));
    }

    private static MonorepoServiceDto row(String repo, String folder, String name, String spec) {
        return new MonorepoServiceDto(repo, folder, name, spec);
    }

    private Map<String, Object> rejectedDetails(MonorepoServiceDto... rows) {
        var thrown = assertThatThrownBy(() -> service.update(TENANT, ADMIN,
                new MonorepoServicesRequest(List.of(rows))))
                .isInstanceOf(InvalidMonorepoServicesException.class);
        InvalidMonorepoServicesException ex = (InvalidMonorepoServicesException) thrown.actual();
        verify(repository, never()).replaceAll(any(), anyList());
        return ex.details();
    }

    @Test
    void updateSavesTheStrippedRowsAndAuditsTheChange() {
        when(repository.findAll(TENANT)).thenReturn(List.of());

        List<MonorepoService> result = service.update(TENANT, ADMIN, new MonorepoServicesRequest(List.of(
                row(" halcyon/platform ", " services/registry/ ", " registry ", " docs/api/registry.openapi.yaml "),
                row("halcyon/platform", "frontend", "web", " "))));

        assertThat(result).containsExactly(
                new MonorepoService("halcyon/platform", "services/registry", "registry", "docs/api/registry.openapi.yaml"),
                new MonorepoService("halcyon/platform", "frontend", "web", null));
        verify(repository).replaceAll(TENANT, result);
        assertThat(audits).singleElement().satisfies(event -> {
            assertThat(event.entityType()).isEqualTo(AuditKind.MONOREPO_SERVICES.entityType());
            assertThat(event.action()).isEqualTo("updated");
        });
    }

    @Test
    void updateWithTheSameRowsWritesNoAudit() {
        when(repository.findAll(TENANT)).thenReturn(List.of(
                new MonorepoService("halcyon/platform", "frontend", "web", null)));

        service.update(TENANT, ADMIN, new MonorepoServicesRequest(List.of(
                row("halcyon/platform", "frontend", "web", null))));

        assertThat(audits).isEmpty();
    }

    @Test
    void updateAcceptsAnEmptyListToClearTheRows() {
        when(repository.findAll(TENANT)).thenReturn(List.of(
                new MonorepoService("halcyon/platform", "frontend", "web", null)));

        assertThat(service.update(TENANT, ADMIN, new MonorepoServicesRequest(List.of()))).isEmpty();
        verify(repository).replaceAll(TENANT, List.of());
    }

    @Test
    void updateRejectsADuplicateServiceNameIgnoringCase() {
        assertThat(rejectedDetails(
                row("halcyon/platform", "services/registry", "registry", null),
                row("halcyon/platform", "frontend", "Registry", null)))
                .containsEntry("services[1].serviceName", "is a duplicate");
    }

    @Test
    void updateRejectsADuplicateRepositoryAndFolderPair() {
        assertThat(rejectedDetails(
                row("halcyon/platform", "frontend", "web", null),
                row("Halcyon/Platform", "frontend", "web2", null)))
                .containsEntry("services[1].folder", "is a duplicate for this repository");
    }

    @Test
    void updateRejectsABadFolderAndABadSpecFileWithTheirReasons() {
        assertThat(rejectedDetails(
                row("halcyon/platform", "/abs", "a", null),
                row("halcyon/platform", "../up", "b", null),
                row("halcyon/platform", "svc/*", "c", null),
                row("halcyon/platform", "ok", "d", "specs/*.yaml"),
                row("halcyon/platform", "", "e", null)))
                .containsEntry("services[0].folder", "must be a relative path")
                .containsEntry("services[1].folder", "must not contain '..'")
                .containsEntry("services[2].folder", "must not contain glob characters")
                .containsEntry("services[3].specPath", "must not contain glob characters")
                .containsEntry("services[4].folder", "must not be blank");
    }

    @Test
    void updateRejectsABadRepositoryAndABadName() {
        assertThat(rejectedDetails(
                row("platform", "a", "a", null),
                row("halcyon/platform", "b", " ", null),
                row("halcyon/platform", "c", "n".repeat(129), null)))
                .containsKey("services[0].repository")
                .containsEntry("services[1].serviceName", "must not be blank")
                .containsKey("services[2].serviceName");
    }

    @Test
    void updateAcceptsAFolderOf256Characters() {
        when(repository.findAll(TENANT)).thenReturn(List.of());

        assertThat(service.update(TENANT, ADMIN, new MonorepoServicesRequest(List.of(
                row("halcyon/platform", "a".repeat(256), "ok", null))))).hasSize(1);
    }

    @Test
    void updateRejectsAFolderOf257Characters() {
        assertThat(rejectedDetails(row("halcyon/platform", "a".repeat(257), "no", null)))
                .containsKey("services[0].folder");
    }

    @Test
    void updateRejectsMoreThan50Rows() {
        List<MonorepoServiceDto> rows = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            rows.add(row("halcyon/platform", "f" + i, "s" + i, null));
        }
        assertThatThrownBy(() -> service.update(TENANT, ADMIN, new MonorepoServicesRequest(rows)))
                .isInstanceOf(InvalidMonorepoServicesException.class);
        verify(repository, never()).replaceAll(any(), anyList());
    }

    @Test
    void updateRejectsANullList() {
        assertThatThrownBy(() -> service.update(TENANT, ADMIN, new MonorepoServicesRequest(null)))
                .isInstanceOf(InvalidMonorepoServicesException.class);
    }

    @Test
    void byRepositoryGroupsTheRowsByLowerCaseRepository() {
        when(repository.findAll(TENANT)).thenReturn(List.of(
                new MonorepoService("Halcyon/Platform", "a", "a", null),
                new MonorepoService("halcyon/platform", "b", "b", null),
                new MonorepoService("halcyon/other", "c", "c", null)));

        Map<String, List<MonorepoService>> grouped = service.byRepository(TENANT);

        assertThat(grouped.get("halcyon/platform")).extracting(MonorepoService::folder).containsExactly("a", "b");
        assertThat(grouped.get("halcyon/other")).hasSize(1);
    }
}
