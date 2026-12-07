package io.cartogra.registry.domain;

import io.cartogra.common.audit.AuditEvent;
import io.cartogra.common.identity.Actor;
import io.cartogra.registry.api.dto.CreateServiceRequest;
import io.cartogra.registry.api.dto.UpdateServiceRequest;
import io.cartogra.registry.domain.event.OwnershipResolvedPayload;
import io.cartogra.registry.domain.event.ServiceRemovedPayload;
import io.cartogra.registry.domain.event.ServiceResyncedPayload;
import io.cartogra.registry.domain.exception.DuplicateServiceNameException;
import io.cartogra.registry.domain.exception.ServiceNotFoundException;
import io.cartogra.registry.domain.exception.TeamNotFoundException;
import io.cartogra.registry.infrastructure.kafka.ServiceLifecycleEventProducer;
import io.cartogra.registry.infrastructure.validation.HealthEndpointValidator;
import io.cartogra.registry.repository.ServiceDiscoveryCommand;
import io.cartogra.registry.repository.ServiceHistoryRepository;
import io.cartogra.registry.repository.ServiceRepository;
import io.cartogra.registry.repository.TeamRepository;
import io.cartogra.web.lock.AdvisoryLockRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ServiceServiceTest {

    private static final Actor ADMIN = Actor.admin(UUID.randomUUID());

    @Mock ServiceRepository serviceRepository;
    @Mock ServiceHistoryRepository historyRepository;
    @Mock TeamRepository teamRepository;
    @Mock ServiceLifecycleEventProducer eventProducer;
    @Mock HealthEndpointValidator healthEndpointValidator;
    @Mock PlanLimitService planLimitService;
    @Mock AdvisoryLockRepository advisoryLockRepository;

    private ServiceService serviceService;
    private final List<AuditEvent> audits = new java.util.ArrayList<>();

    @BeforeEach
    void setUp() {
        lenient().when(planLimitService.getLimits(any()))
                .thenReturn(new PlanLimits(PlanLimits.UNLIMITED, PlanLimits.UNLIMITED, PlanLimits.UNLIMITED, PlanLimits.UNLIMITED));
        lenient().when(advisoryLockRepository.tryAcquireLock(anyLong())).thenReturn(true);
        serviceService = new ServiceService(
                serviceRepository, historyRepository, teamRepository,
                new ObjectMapper(), eventProducer, healthEndpointValidator, planLimitService,
                advisoryLockRepository, audits::add);
    }

    // ── create ────────────────────────────────────────────────────────────────

    @Test
    void createSavesAndPublishesRegisteredEvent() {
        UUID tenantId = UUID.randomUUID();
        var req = new CreateServiceRequest("payments", null, null, null, null, null, null);
        Service saved = service(tenantId, "payments");
        when(serviceRepository.existsByName(tenantId, "payments", null)).thenReturn(false);
        when(serviceRepository.save(any())).thenReturn(saved);

        serviceService.create(tenantId, ADMIN, req);

        verify(serviceRepository).save(any());
        verify(historyRepository).save(any());
        var captor = ArgumentCaptor.forClass(Service.class);
        verify(eventProducer).publishRegistered(captor.capture());
        assertThat(captor.getValue().name()).isEqualTo("payments");
        assertThat(captor.getValue().tenantId()).isEqualTo(tenantId);
    }

    @Test
    void createDuplicateNameThrowsWithoutPersisting() {
        UUID tenantId = UUID.randomUUID();
        var req = new CreateServiceRequest("payments", null, null, null, null, null, null);
        when(serviceRepository.existsByName(tenantId, "payments", null)).thenReturn(true);

        assertThatThrownBy(() -> serviceService.create(tenantId, ADMIN, req))
                .isInstanceOf(DuplicateServiceNameException.class);

        verify(serviceRepository, never()).save(any());
        verifyNoInteractions(eventProducer);
    }

    @Test
    void createWithUnknownTeamThrows() {
        UUID tenantId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        var req = new CreateServiceRequest("payments", null, teamId, null, null, null, null);
        when(serviceRepository.existsByName(tenantId, "payments", null)).thenReturn(false);
        when(teamRepository.findById(tenantId, teamId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> serviceService.create(tenantId, ADMIN, req))
                .isInstanceOf(TeamNotFoundException.class);

        verify(serviceRepository, never()).save(any());
        verifyNoInteractions(eventProducer);
    }

    @Test
    void createByMemberForTeamTheyDoNotBelongToIsDenied() {
        UUID tenantId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        var req = new CreateServiceRequest("payments", null, teamId, null, null, null, null);
        when(teamRepository.findById(tenantId, teamId)).thenReturn(Optional.of(
                new Team(teamId, tenantId, "other", Instant.now(), Instant.now(), null)));
        when(teamRepository.isMember(tenantId, teamId, userId)).thenReturn(false);

        assertThatThrownBy(() -> serviceService.create(tenantId, Actor.user(userId), req))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        verify(serviceRepository, never()).save(any());
        verifyNoInteractions(eventProducer);
        verify(advisoryLockRepository).releaseLock(anyLong());
    }

    @Test
    void createOrphanByMemberIsDenied() {
        UUID tenantId = UUID.randomUUID();
        var req = new CreateServiceRequest("payments", null, null, null, null, null, null);

        assertThatThrownBy(() -> serviceService.create(tenantId, Actor.user(UUID.randomUUID()), req))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        verify(serviceRepository, never()).save(any());
    }

    @Test
    void createByMemberOfTheTeamSucceeds() {
        UUID tenantId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        var req = new CreateServiceRequest("payments", null, teamId, null, null, null, null);
        when(teamRepository.findById(tenantId, teamId)).thenReturn(Optional.of(
                new Team(teamId, tenantId, "mine", Instant.now(), Instant.now(), null)));
        when(teamRepository.isMember(tenantId, teamId, userId)).thenReturn(true);
        when(serviceRepository.save(any())).thenReturn(service(tenantId, "payments"));

        serviceService.create(tenantId, Actor.user(userId), req);

        verify(serviceRepository).save(any());
    }

    @Test
    void createAcquiresAndReleasesPlanLimitLockAroundCountCheckAndSave() {
        UUID tenantId = UUID.randomUUID();
        var req = new CreateServiceRequest("payments", null, null, null, null, null, null);
        Service saved = service(tenantId, "payments");
        when(serviceRepository.existsByName(tenantId, "payments", null)).thenReturn(false);
        // Finite limit so the count-check isn't short-circuited by PlanLimits.UNLIMITED.
        when(planLimitService.getLimits(tenantId))
                .thenReturn(new PlanLimits(10, PlanLimits.UNLIMITED, PlanLimits.UNLIMITED, PlanLimits.UNLIMITED));
        when(serviceRepository.count(eq(tenantId), any())).thenReturn(0L);
        when(serviceRepository.save(any())).thenReturn(saved);

        serviceService.create(tenantId, ADMIN, req);

        InOrder inOrder = inOrder(advisoryLockRepository, serviceRepository);
        inOrder.verify(advisoryLockRepository).tryAcquireLock(anyLong());
        inOrder.verify(serviceRepository).count(eq(tenantId), any());
        inOrder.verify(serviceRepository).save(any());
        inOrder.verify(advisoryLockRepository).releaseLock(anyLong());
    }

    @Test
    void createReleasesLockWhenPlanLimitExceeded() {
        UUID tenantId = UUID.randomUUID();
        var req = new CreateServiceRequest("payments", null, null, null, null, null, null);
        when(serviceRepository.existsByName(tenantId, "payments", null)).thenReturn(false);
        when(planLimitService.getLimits(tenantId))
                .thenReturn(new PlanLimits(0, PlanLimits.UNLIMITED, PlanLimits.UNLIMITED, PlanLimits.UNLIMITED));
        when(serviceRepository.count(eq(tenantId), any())).thenReturn(5L);

        assertThatThrownBy(() -> serviceService.create(tenantId, ADMIN, req))
                .isInstanceOf(io.cartogra.registry.domain.exception.PlanLimitExceededException.class);

        verify(advisoryLockRepository).tryAcquireLock(anyLong());
        verify(advisoryLockRepository).releaseLock(anyLong());
        verify(serviceRepository, never()).save(any());
    }

    @Test
    void createThrowsWhenPlanLimitLockCannotBeAcquired() {
        UUID tenantId = UUID.randomUUID();
        var req = new CreateServiceRequest("payments", null, null, null, null, null, null);
        when(serviceRepository.existsByName(tenantId, "payments", null)).thenReturn(false);
        when(advisoryLockRepository.tryAcquireLock(anyLong())).thenReturn(false);

        assertThatThrownBy(() -> serviceService.create(tenantId, ADMIN, req))
                .isInstanceOf(IllegalStateException.class);

        verify(advisoryLockRepository, never()).releaseLock(anyLong());
        verify(serviceRepository, never()).save(any());
    }

    @Test
    void createValidatesHealthEndpointWhenProvided() {
        UUID tenantId = UUID.randomUUID();
        var req = new CreateServiceRequest("payments", null, null, null, null, null, "http://example.com/health");
        Service saved = service(tenantId, "payments");
        when(serviceRepository.existsByName(tenantId, "payments", null)).thenReturn(false);
        when(serviceRepository.save(any())).thenReturn(saved);

        serviceService.create(tenantId, ADMIN, req);

        verify(healthEndpointValidator).validate("http://example.com/health");
    }

    // ── update ────────────────────────────────────────────────────────────────

    @Test
    void updateSavesAndPublishesUpdatedEvent() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        Service existing = service(tenantId, serviceId, "old");
        Service saved = service(tenantId, serviceId, "new");
        var req = new UpdateServiceRequest("new", null, null, null, null, null, null, null, null, null, null, null);
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(existing));
        when(serviceRepository.existsByName(tenantId, "new", serviceId)).thenReturn(false);
        when(serviceRepository.save(any())).thenReturn(saved);

        serviceService.update(tenantId, ADMIN, serviceId, req);

        verify(serviceRepository).save(any());
        verify(historyRepository).save(any());
        verify(eventProducer).publishUpdated(any());
    }

    @Test
    void updateNotFoundThrowsWithoutPublishing() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        var req = new UpdateServiceRequest("new", null, null, null, null, null, null, null, null, null, null, null);
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> serviceService.update(tenantId, ADMIN, serviceId, req))
                .isInstanceOf(ServiceNotFoundException.class);

        verifyNoInteractions(eventProducer);
    }

    @Test
    void updateDuplicateNameThrows() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        Service existing = service(tenantId, serviceId, "old");
        var req = new UpdateServiceRequest("taken", null, null, null, null, null, null, null, null, null, null, null);
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(existing));
        when(serviceRepository.existsByName(tenantId, "taken", serviceId)).thenReturn(true);

        assertThatThrownBy(() -> serviceService.update(tenantId, ADMIN, serviceId, req))
                .isInstanceOf(DuplicateServiceNameException.class);

        verifyNoInteractions(eventProducer);
    }

    @Test
    void updateOrphanServiceByNonAdminIsDenied() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Service existing = service(tenantId, serviceId, "old"); // teamId is null (orphan)
        var req = new UpdateServiceRequest("new", null, null, null, null, null, null, null, null, null, null, null);
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> serviceService.update(tenantId, Actor.user(userId), serviceId, req))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        verifyNoInteractions(eventProducer);
    }

    @Test
    void updateByOwningTeamMemberSucceeds() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Service existing = serviceWithTeam(tenantId, serviceId, "old", teamId);
        Service saved = serviceWithTeam(tenantId, serviceId, "new", teamId);
        var req = new UpdateServiceRequest("new", null, null, null, null, null, null, null, null, null, null, null);
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(existing));
        when(teamRepository.isMember(tenantId, teamId, userId)).thenReturn(true);
        when(serviceRepository.existsByName(tenantId, "new", serviceId)).thenReturn(false);
        when(serviceRepository.save(any())).thenReturn(saved);

        serviceService.update(tenantId, Actor.user(userId), serviceId, req);

        verify(eventProducer).publishUpdated(any());
    }

    // ── delete ────────────────────────────────────────────────────────────────

    @Test
    void deleteSoftDeletesAndPublishesDeletedEvent() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        Service existing = service(tenantId, serviceId, "payments");
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(existing));

        serviceService.delete(tenantId, ADMIN, serviceId);

        verify(serviceRepository).softDelete(tenantId, serviceId);
        verify(historyRepository).save(any());
        var captor = ArgumentCaptor.forClass(Instant.class);
        verify(eventProducer).publishDeleted(eq(existing), captor.capture());
        assertThat(captor.getValue()).isNotNull();
    }

    @Test
    void deleteNotFoundThrowsWithoutPublishing() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> serviceService.delete(tenantId, ADMIN, serviceId))
                .isInstanceOf(ServiceNotFoundException.class);

        verifyNoInteractions(eventProducer);
    }

    @Test
    void deleteByOwningTeamMemberSucceeds() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Service existing = serviceWithTeam(tenantId, serviceId, "payments", teamId);
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(existing));
        when(teamRepository.isMember(tenantId, teamId, userId)).thenReturn(true);

        serviceService.delete(tenantId, Actor.user(userId), serviceId);

        verify(serviceRepository).softDelete(tenantId, serviceId);
        verify(eventProducer).publishDeleted(eq(existing), any());
    }

    @Test
    void deleteByNonMemberIsDenied() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Service existing = serviceWithTeam(tenantId, serviceId, "payments", teamId);
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(existing));
        when(teamRepository.isMember(tenantId, teamId, userId)).thenReturn(false);

        assertThatThrownBy(() -> serviceService.delete(tenantId, Actor.user(userId), serviceId))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        verify(serviceRepository, never()).softDelete(any(), any());
        verifyNoInteractions(eventProducer);
    }

    @Test
    void deleteByUnauthenticatedNonMemberIsDenied() {
        // requestedBy = null with no team membership — this used to be the unauthorized bypass.
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Service existing = serviceWithTeam(tenantId, serviceId, "payments", teamId);
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> serviceService.delete(tenantId, Actor.ANONYMOUS, serviceId))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        verify(serviceRepository, never()).softDelete(any(), any());
        verifyNoInteractions(eventProducer);
    }

    // ── get ───────────────────────────────────────────────────────────────────

    @Test
    void getNotFoundThrows() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> serviceService.get(tenantId, serviceId))
                .isInstanceOf(ServiceNotFoundException.class);
    }

    // ── assignOwner ───────────────────────────────────────────────────────────

    @Test
    void assignOwnerUpdatesTeamAndPublishesUpdatedEvent() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Service existing = service(tenantId, serviceId, "payments");
        Service saved = serviceWithTeam(tenantId, serviceId, "payments", teamId);
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(existing));
        when(teamRepository.findById(tenantId, teamId)).thenReturn(Optional.of(team(tenantId, teamId)));
        when(serviceRepository.save(any())).thenReturn(saved);

        serviceService.assignOwner(tenantId, ADMIN, serviceId, teamId);

        var captor = ArgumentCaptor.forClass(Service.class);
        verify(serviceRepository).save(captor.capture());
        assertThat(captor.getValue().teamId()).isEqualTo(teamId);
        verify(eventProducer).publishUpdated(any());
    }

    @Test
    void assignOwnerServiceNotFoundThrows() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> serviceService.assignOwner(tenantId, ADMIN, serviceId, UUID.randomUUID()))
                .isInstanceOf(ServiceNotFoundException.class);

        verifyNoInteractions(eventProducer);
    }

    @Test
    void assignOwnerTeamNotFoundThrows() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Service existing = service(tenantId, serviceId, "payments");
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(existing));
        when(teamRepository.findById(tenantId, teamId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> serviceService.assignOwner(tenantId, ADMIN, serviceId, teamId))
                .isInstanceOf(TeamNotFoundException.class);

        verifyNoInteractions(eventProducer);
    }

    @Test
    void assignOwnerByOwningTeamMemberSucceeds() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID currentTeamId = UUID.randomUUID();
        UUID newTeamId = UUID.randomUUID();
        Service existing = serviceWithTeam(tenantId, serviceId, "payments", currentTeamId);
        Service saved = serviceWithTeam(tenantId, serviceId, "payments", newTeamId);
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(existing));
        when(teamRepository.isMember(tenantId, currentTeamId, userId)).thenReturn(true);
        when(teamRepository.findById(tenantId, newTeamId)).thenReturn(Optional.of(team(tenantId, newTeamId)));
        when(serviceRepository.save(any())).thenReturn(saved);

        serviceService.assignOwner(tenantId, Actor.user(userId), serviceId, newTeamId);

        verify(eventProducer).publishUpdated(any());
    }

    @Test
    void assignOwnerByNonMemberIsDenied() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID newTeamId = UUID.randomUUID();
        Service existing = serviceWithTeam(tenantId, serviceId, "payments", teamId);
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(existing));
        when(teamRepository.isMember(tenantId, teamId, userId)).thenReturn(false);

        assertThatThrownBy(() -> serviceService.assignOwner(tenantId, Actor.user(userId), serviceId, newTeamId))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        verify(serviceRepository, never()).save(any());
        verifyNoInteractions(eventProducer);
    }

    @Test
    void assignOwnerByUnauthenticatedNonMemberIsDenied() {
        // requestedBy = null with no team membership — this used to be the unauthorized bypass.
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Service existing = serviceWithTeam(tenantId, serviceId, "payments", teamId);
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> serviceService.assignOwner(tenantId, Actor.ANONYMOUS, serviceId, UUID.randomUUID()))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        verify(serviceRepository, never()).save(any());
        verifyNoInteractions(eventProducer);
    }

    @Test
    void assignOwnerBySystemActorBypassesOwningTeamCheck() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Service existing = service(tenantId, serviceId, "payments");
        Service saved = serviceWithTeam(tenantId, serviceId, "payments", teamId);
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(existing));
        when(teamRepository.findById(tenantId, teamId)).thenReturn(Optional.of(team(tenantId, teamId)));
        when(serviceRepository.save(any())).thenReturn(saved);

        serviceService.assignOwner(tenantId, Actor.SYSTEM, serviceId, teamId);

        verify(eventProducer).publishUpdated(any());
    }

    // ── resolveOwnership ──────────────────────────────────────────────────────

    @Test
    void resolveOwnershipAssignsTeamWhenServiceHasNoOwner() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Service orphan = service(tenantId, serviceId, "payments");
        Team team = team(tenantId, teamId, "platform");
        Service withTeam = serviceWithTeam(tenantId, serviceId, "payments", teamId);
        var payload = new OwnershipResolvedPayload(tenantId, null, "org/repo", List.of("platform"), Map.of());

        when(serviceRepository.findByRepositoryPath(tenantId, "org/repo")).thenReturn(Optional.of(orphan));
        when(teamRepository.findByTenantAndSlug(tenantId, "platform")).thenReturn(List.of(team));
        when(teamRepository.findById(tenantId, teamId)).thenReturn(Optional.of(team));
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(orphan));
        when(serviceRepository.save(any())).thenReturn(withTeam);

        serviceService.resolveOwnership(payload);

        verify(serviceRepository).save(any());
        verify(eventProducer).publishUpdated(any());
    }

    @Test
    void resolveOwnershipSkipsWhenServiceNotFound() {
        UUID tenantId = UUID.randomUUID();
        var payload = new OwnershipResolvedPayload(tenantId, null, "org/repo", List.of("platform"), Map.of());
        when(serviceRepository.findByRepositoryPath(tenantId, "org/repo")).thenReturn(Optional.empty());

        serviceService.resolveOwnership(payload);

        verifyNoInteractions(eventProducer);
        verify(serviceRepository, never()).save(any());
    }

    @Test
    void resolveOwnershipFindsScmServiceByExternalIdBeforeRepositoryUrl() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Service orphan = service(tenantId, serviceId, "payments");
        Team team = team(tenantId, teamId, "Payments");
        var payload = new OwnershipResolvedPayload(tenantId, null, "Halcyon/payments", List.of("payments"), Map.of());

        when(serviceRepository.findByExternalId(tenantId, "Halcyon/payments")).thenReturn(Optional.of(orphan));
        when(teamRepository.findByTenantAndSlug(tenantId, "payments")).thenReturn(List.of(team));
        when(teamRepository.findById(tenantId, teamId)).thenReturn(Optional.of(team));
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(orphan));
        when(serviceRepository.save(any())).thenReturn(serviceWithTeam(tenantId, serviceId, "payments", teamId));

        serviceService.resolveOwnership(payload);

        verify(serviceRepository, never()).findByRepositoryPath(any(), any());
        verify(eventProducer).publishUpdated(any());
    }

    @Test
    void resolveOwnershipSkipsWhenServiceAlreadyHasOwner() {
        UUID tenantId = UUID.randomUUID();
        Service owned = serviceWithTeam(tenantId, UUID.randomUUID(), "payments", UUID.randomUUID());
        var payload = new OwnershipResolvedPayload(tenantId, null, "org/repo", List.of("platform"), Map.of());
        when(serviceRepository.findByRepositoryPath(tenantId, "org/repo")).thenReturn(Optional.of(owned));

        serviceService.resolveOwnership(payload);

        verifyNoInteractions(eventProducer);
        verify(serviceRepository, never()).save(any());
    }

    @Test
    void resolveOwnershipSkipsWhenOwnerTeamsEmpty() {
        UUID tenantId = UUID.randomUUID();
        Service orphan = service(tenantId, "payments");
        var payload = new OwnershipResolvedPayload(tenantId, null, "org/repo", List.of(), Map.of());
        when(serviceRepository.findByRepositoryPath(tenantId, "org/repo")).thenReturn(Optional.of(orphan));

        serviceService.resolveOwnership(payload);

        verifyNoInteractions(eventProducer);
    }

    @Test
    void resolveOwnershipSkipsWhenSeveralTeamsMatch() {
        UUID tenantId = UUID.randomUUID();
        Service orphan = service(tenantId, "payments");
        var payload = new OwnershipResolvedPayload(tenantId, null, "org/repo", List.of("team-a", "team-b"), Map.of());
        when(serviceRepository.findByRepositoryPath(tenantId, "org/repo")).thenReturn(Optional.of(orphan));
        when(teamRepository.findByTenantAndSlug(tenantId, "team-a"))
                .thenReturn(List.of(team(tenantId, UUID.randomUUID(), "Team A")));
        when(teamRepository.findByTenantAndSlug(tenantId, "team-b"))
                .thenReturn(List.of(team(tenantId, UUID.randomUUID(), "Team B")));

        serviceService.resolveOwnership(payload);

        verifyNoInteractions(eventProducer);
        verify(serviceRepository, never()).save(any());
    }

    @Test
    void resolveOwnershipSkipsWhenOneHandleSlugMatchesSeveralTeams() {
        UUID tenantId = UUID.randomUUID();
        Service orphan = service(tenantId, "payments");
        var payload = new OwnershipResolvedPayload(tenantId, null, "org/repo", List.of("payments-team"), Map.of());
        when(serviceRepository.findByRepositoryPath(tenantId, "org/repo")).thenReturn(Optional.of(orphan));
        when(teamRepository.findByTenantAndSlug(tenantId, "payments-team")).thenReturn(List.of(
                team(tenantId, UUID.randomUUID(), "Payments Team"),
                team(tenantId, UUID.randomUUID(), "payments-team")));

        serviceService.resolveOwnership(payload);

        verifyNoInteractions(eventProducer);
        verify(serviceRepository, never()).save(any());
    }

    @Test
    void resolveOwnershipAssignsWhenOnlyOneHandleMatchesATeam() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Service orphan = service(tenantId, serviceId, "payments");
        Team team = team(tenantId, teamId, "Platform Team");
        var payload = new OwnershipResolvedPayload(tenantId, null, "org/repo", List.of("alice", "Platform Team"), Map.of());

        when(serviceRepository.findByRepositoryPath(tenantId, "org/repo")).thenReturn(Optional.of(orphan));
        when(teamRepository.findByTenantAndSlug(tenantId, "alice")).thenReturn(List.of());
        when(teamRepository.findByTenantAndSlug(tenantId, "platform-team")).thenReturn(List.of(team));
        when(teamRepository.findById(tenantId, teamId)).thenReturn(Optional.of(team));
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(orphan));
        when(serviceRepository.save(any())).thenReturn(serviceWithTeam(tenantId, serviceId, "payments", teamId));

        serviceService.resolveOwnership(payload);

        verify(serviceRepository).save(argThat(s -> teamId.equals(s.teamId())));
        verify(eventProducer).publishUpdated(any());
    }

    @Test
    void resolveOwnershipTreatsHandlesForTheSameTeamAsOneMatch() {
        UUID tenantId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Service orphan = service(tenantId, serviceId, "payments");
        Team team = team(tenantId, teamId, "Payments");
        var payload = new OwnershipResolvedPayload(tenantId, null, "org/repo", List.of("payments", "Payments"), Map.of());

        when(serviceRepository.findByRepositoryPath(tenantId, "org/repo")).thenReturn(Optional.of(orphan));
        when(teamRepository.findByTenantAndSlug(tenantId, "payments")).thenReturn(List.of(team));
        when(teamRepository.findById(tenantId, teamId)).thenReturn(Optional.of(team));
        when(serviceRepository.findById(tenantId, serviceId)).thenReturn(Optional.of(orphan));
        when(serviceRepository.save(any())).thenReturn(serviceWithTeam(tenantId, serviceId, "payments", teamId));

        serviceService.resolveOwnership(payload);

        verify(eventProducer).publishUpdated(any());
    }

    @Test
    void resolveOwnershipSkipsWhenTeamNotInRegistry() {
        UUID tenantId = UUID.randomUUID();
        Service orphan = service(tenantId, "payments");
        var payload = new OwnershipResolvedPayload(tenantId, null, "org/repo", List.of("unknown-team"), Map.of());
        when(serviceRepository.findByRepositoryPath(tenantId, "org/repo")).thenReturn(Optional.of(orphan));
        when(teamRepository.findByTenantAndSlug(tenantId, "unknown-team")).thenReturn(List.of());

        serviceService.resolveOwnership(payload);

        verifyNoInteractions(eventProducer);
    }

    // ── countByConnectionId ───────────────────────────────────────────────────

    @Test
    void countByConnectionIdDelegatesToRepositoryAndReturnsResult() {
        UUID tenantId = UUID.randomUUID();
        UUID connId = UUID.randomUUID();
        when(serviceRepository.countByConnectionId(tenantId)).thenReturn(Map.of(connId, 5L));

        var result = serviceService.countByConnectionId(tenantId);

        assertThat(result).containsEntry(connId, 5L);
        verify(serviceRepository).countByConnectionId(tenantId);
    }

    @Test
    void countByConnectionIdReturnsEmptyMapWhenNoServices() {
        UUID tenantId = UUID.randomUUID();
        when(serviceRepository.countByConnectionId(tenantId)).thenReturn(Map.of());

        var result = serviceService.countByConnectionId(tenantId);

        assertThat(result).isEmpty();
    }

    // ── upsertDiscovered ──────────────────────────────────────────────────────

    @Test
    void upsertDiscoveredCreatesNewServiceAndRecordsHistory() {
        UUID tenantId = UUID.randomUUID();
        var command = new ServiceDiscoveryCommand(tenantId, null, "github", "ext-123",
                "payments", null, null, null, null, null, null,
                List.of(), "HEALTHY", null, null, null);
        when(serviceRepository.findByExternalId(tenantId, "ext-123")).thenReturn(Optional.empty());
        when(serviceRepository.findByName(tenantId, "payments")).thenReturn(Optional.empty());
        Service saved = service(tenantId, "payments");
        when(serviceRepository.save(any())).thenReturn(saved);

        serviceService.upsertDiscovered(command);

        verify(serviceRepository).save(any());
        verify(historyRepository).save(any());
        verify(eventProducer).publishRegistered(saved);
    }

    @Test
    void upsertDiscoveredUpdatesExistingServiceAndRecordsHistory() {
        UUID tenantId = UUID.randomUUID();
        var command = new ServiceDiscoveryCommand(tenantId, null, "github", "ext-123",
                "payments", "new description", null, null, null, null, null,
                List.of(), "HEALTHY", null, null, null);
        Service existing = service(tenantId, "payments");
        when(serviceRepository.findByExternalId(tenantId, "ext-123")).thenReturn(Optional.of(existing));
        Service saved = service(tenantId, "payments");
        when(serviceRepository.save(any())).thenReturn(saved);

        serviceService.upsertDiscovered(command);

        verify(serviceRepository).save(any());
        verify(historyRepository).save(any());
        verify(eventProducer).publishUpdated(saved);
    }

    @Test
    void upsertDiscoveredSkipsHistoryWhenNothingChanged() {
        UUID tenantId = UUID.randomUUID();
        // Command matches the existing service exactly — no field differs.
        Service existing = service(tenantId, "payments");
        var command = new ServiceDiscoveryCommand(tenantId, existing.connectionId(), existing.source(),
                existing.externalId(), existing.name(), existing.description(), existing.repositoryUrl(),
                existing.repositoryRef(), existing.k8sCluster(), existing.k8sNamespace(), existing.k8sDeployment(),
                existing.techStack() != null ? existing.techStack() : List.of(),
                existing.healthStatus().toDbValue(), existing.healthEndpoint(),
                existing.lastCommitAt(), existing.lastCommitSha());
        // service() helper has null source and null externalId, so the non-K8s path falls
        // through to findByName (externalId is null → skip findByExternalId).
        when(serviceRepository.findByName(tenantId, "payments")).thenReturn(Optional.of(existing));

        serviceService.upsertDiscovered(command);

        verify(serviceRepository, never()).save(any());
        verifyNoInteractions(historyRepository);
        verifyNoInteractions(eventProducer);
    }

    @Test
    void upsertDiscoveredValidatesHealthEndpoint() {
        UUID tenantId = UUID.randomUUID();
        var command = new ServiceDiscoveryCommand(tenantId, null, "github", "ext-123",
                "payments", null, null, null, null, null, null,
                List.of(), "HEALTHY", "http://example.com/health", null, null);
        when(serviceRepository.findByExternalId(tenantId, "ext-123")).thenReturn(Optional.empty());
        when(serviceRepository.findByName(tenantId, "payments")).thenReturn(Optional.empty());
        when(serviceRepository.save(any())).thenReturn(service(tenantId, "payments"));

        serviceService.upsertDiscovered(command);

        verify(healthEndpointValidator).validate("http://example.com/health");
    }

    @Test
    void upsertDiscoveredSkipsValidationForKubernetesSource() {
        UUID tenantId = UUID.randomUUID();
        var command = new ServiceDiscoveryCommand(tenantId, null, "kubernetes", null,
                "my-svc", null, null, null, null, "prod", null,
                List.of(), "HEALTHY", "http://my-svc.prod.svc.cluster.local:8080/actuator/health/ready", null, null);
        when(serviceRepository.findByK8sIdentity(tenantId, null, "prod", "my-svc")).thenReturn(Optional.empty());
        when(serviceRepository.findByNameForK8sClaim(tenantId, "my-svc")).thenReturn(Optional.empty());
        when(serviceRepository.save(any())).thenReturn(service(tenantId, "my-svc"));

        serviceService.upsertDiscovered(command);

        verifyNoInteractions(healthEndpointValidator);
    }

    @Test
    void upsertDiscoveredPreservesKubernetesHealthWhenScmSyncs() {
        UUID tenantId = UUID.randomUUID();
        Instant now = Instant.now();
        Service k8sSvc = new Service(UUID.randomUUID(), tenantId, "payments", null, null, null,
                null, null, ServiceHealthStatus.HEALTHY, null, now, now, null,
                "prod/payments", null, "kubernetes", null, "prod", "default", "payments-deploy",
                null, null, null, null, null, null, null, null, null);
        var scmCommand = new ServiceDiscoveryCommand(tenantId, null, "github", "prod/payments",
                "payments", null, "https://github.com/org/payments", null, null, null, null,
                List.of(), "UNKNOWN", null, null, null);
        when(serviceRepository.findByExternalId(tenantId, "prod/payments")).thenReturn(Optional.of(k8sSvc));
        when(serviceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        serviceService.upsertDiscovered(scmCommand);

        var captor = org.mockito.ArgumentCaptor.forClass(Service.class);
        verify(serviceRepository).save(captor.capture());
        assertThat(captor.getValue().healthStatus()).isEqualTo(ServiceHealthStatus.HEALTHY);
        assertThat(captor.getValue().source()).isEqualTo("kubernetes");
    }

    @Test
    void upsertDiscoveredDoesNotDowngradeKubernetesHealthToUnknown() {
        UUID tenantId = UUID.randomUUID();
        Instant now = Instant.now();
        Service k8sSvc = new Service(UUID.randomUUID(), tenantId, "payments", null, null, null,
                null, null, ServiceHealthStatus.HEALTHY, null, now, now, null,
                "prod/payments", null, "kubernetes", null, "prod", "default", "payments-deploy",
                null, null, null, null, null, null, null, null, null);
        // description differs so a save is triggered — lets us inspect the preserved health status
        var k8sCommand = new ServiceDiscoveryCommand(tenantId, null, "kubernetes", null,
                "payments", "updated description", null, null, "prod", "default", "payments-deploy",
                List.of(), "UNKNOWN", null, null, null);
        when(serviceRepository.findByK8sIdentity(tenantId, "prod", "default", "payments")).thenReturn(Optional.of(k8sSvc));
        when(serviceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        serviceService.upsertDiscovered(k8sCommand);

        var captor = org.mockito.ArgumentCaptor.forClass(Service.class);
        verify(serviceRepository).save(captor.capture());
        assertThat(captor.getValue().healthStatus()).isEqualTo(ServiceHealthStatus.HEALTHY);
    }

    // ── setTeamServices ───────────────────────────────────────────────────────

    @Test
    void setTeamServicesTakesAddedAndOrphansRemovedInBulk() {
        UUID tenantId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID otherTeam = UUID.randomUUID();
        Service kept = serviceWithTeam(tenantId, UUID.randomUUID(), "kept", teamId);
        Service dropped = serviceWithTeam(tenantId, UUID.randomUUID(), "dropped", teamId);
        Service orphan = service(tenantId, UUID.randomUUID(), "orphan");
        Service taken = serviceWithTeam(tenantId, UUID.randomUUID(), "taken", otherTeam);
        when(serviceRepository.findByTeam(tenantId, teamId)).thenReturn(List.of(kept, dropped));
        when(serviceRepository.findByIds(tenantId, Set.of(orphan.id(), taken.id()))).thenReturn(List.of(orphan, taken));

        serviceService.setTeamServices(tenantId, ADMIN, teamId, Set.of(kept.id(), orphan.id(), taken.id()));

        verify(serviceRepository).updateTeam(eq(tenantId), eq(Set.of(orphan.id(), taken.id())), eq(teamId), any());
        verify(serviceRepository).updateTeam(eq(tenantId), eq(List.of(dropped.id())), isNull(), any());
        verify(serviceRepository, never()).save(any());
        verify(historyRepository, never()).save(any());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ServiceSnapshot>> snapshots = ArgumentCaptor.forClass(List.class);
        verify(historyRepository).saveAll(snapshots.capture());
        assertThat(snapshots.getValue()).extracting(ServiceSnapshot::serviceId)
                .containsExactlyInAnyOrder(orphan.id(), taken.id(), dropped.id());
        assertThat(audits).extracting(AuditEvent::entityId)
                .containsExactlyInAnyOrder(orphan.id(), taken.id(), dropped.id());
        assertThat(audits).extracting(AuditEvent::action).containsOnly("owner_changed");
        ArgumentCaptor<Service> published = ArgumentCaptor.forClass(Service.class);
        verify(eventProducer, times(3)).publishUpdated(published.capture());
        assertThat(published.getAllValues()).filteredOn(s -> s.id().equals(dropped.id()))
                .singleElement().extracting(Service::teamId).isNull();
        assertThat(published.getAllValues()).filteredOn(s -> !s.id().equals(dropped.id()))
                .extracting(Service::teamId).containsOnly(teamId);
    }

    @Test
    void setTeamServicesWithNoChangeWritesNothing() {
        UUID tenantId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Service kept = serviceWithTeam(tenantId, UUID.randomUUID(), "kept", teamId);
        when(serviceRepository.findByTeam(tenantId, teamId)).thenReturn(List.of(kept));
        when(serviceRepository.findByIds(tenantId, Set.of())).thenReturn(List.of());

        serviceService.setTeamServices(tenantId, ADMIN, teamId, Set.of(kept.id()));

        verify(serviceRepository, never()).updateTeam(any(), any(), any(), any());
        verifyNoInteractions(historyRepository, eventProducer);
        assertThat(audits).isEmpty();
    }

    @Test
    void setTeamServicesWithUnknownIdThrowsBeforeWriting() {
        UUID tenantId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID unknown = UUID.randomUUID();
        when(serviceRepository.findByTeam(tenantId, teamId)).thenReturn(List.of());
        when(serviceRepository.findByIds(tenantId, Set.of(unknown))).thenReturn(List.of());

        assertThatThrownBy(() -> serviceService.setTeamServices(tenantId, ADMIN, teamId, Set.of(unknown)))
                .isInstanceOf(ServiceNotFoundException.class);

        verify(serviceRepository, never()).updateTeam(any(), any(), any(), any());
        verifyNoInteractions(historyRepository, eventProducer);
    }

    @Test
    void setTeamServicesLetsAMemberTakeFromATeamTheyBelongTo() {
        UUID tenantId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID otherTeam = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Service taken = serviceWithTeam(tenantId, UUID.randomUUID(), "taken", otherTeam);
        when(serviceRepository.findByTeam(tenantId, teamId)).thenReturn(List.of());
        when(serviceRepository.findByIds(tenantId, Set.of(taken.id()))).thenReturn(List.of(taken));
        when(teamRepository.findTeamIdsByMember(tenantId, userId)).thenReturn(Set.of(teamId, otherTeam));

        serviceService.setTeamServices(tenantId, Actor.user(userId), teamId, Set.of(taken.id()));

        verify(serviceRepository).updateTeam(eq(tenantId), eq(Set.of(taken.id())), eq(teamId), any());
    }

    @Test
    void setTeamServicesRejectsAMemberTakingFromAnotherTeam() {
        UUID tenantId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Service taken = serviceWithTeam(tenantId, UUID.randomUUID(), "taken", UUID.randomUUID());
        when(serviceRepository.findByTeam(tenantId, teamId)).thenReturn(List.of());
        when(serviceRepository.findByIds(tenantId, Set.of(taken.id()))).thenReturn(List.of(taken));
        when(teamRepository.findTeamIdsByMember(tenantId, userId)).thenReturn(Set.of(teamId));

        assertThatThrownBy(() -> serviceService.setTeamServices(tenantId, Actor.user(userId), teamId, Set.of(taken.id())))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        verify(serviceRepository, never()).updateTeam(any(), any(), any(), any());
        verifyNoInteractions(historyRepository, eventProducer);
    }

    @Test
    void setTeamServicesRejectsAMemberTakingAnOrphan() {
        UUID tenantId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Service orphan = service(tenantId, UUID.randomUUID(), "orphan");
        when(serviceRepository.findByTeam(tenantId, teamId)).thenReturn(List.of());
        when(serviceRepository.findByIds(tenantId, Set.of(orphan.id()))).thenReturn(List.of(orphan));
        when(teamRepository.findTeamIdsByMember(tenantId, userId)).thenReturn(Set.of(teamId));

        assertThatThrownBy(() -> serviceService.setTeamServices(tenantId, Actor.user(userId), teamId, Set.of(orphan.id())))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        verify(serviceRepository, never()).updateTeam(any(), any(), any(), any());
    }

    @Test
    void setTeamServicesLetsAMemberOrphanTheirOwnTeamsServices() {
        UUID tenantId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Service dropped = serviceWithTeam(tenantId, UUID.randomUUID(), "dropped", teamId);
        when(serviceRepository.findByTeam(tenantId, teamId)).thenReturn(List.of(dropped));
        when(serviceRepository.findByIds(tenantId, Set.of())).thenReturn(List.of());

        serviceService.setTeamServices(tenantId, Actor.user(UUID.randomUUID()), teamId, Set.of());

        verify(serviceRepository).updateTeam(eq(tenantId), eq(List.of(dropped.id())), isNull(), any());
        verify(teamRepository, never()).findTeamIdsByMember(any(), any());
    }

    @Test
    void withTeamChangesOnlyTheOwnerAndUpdatedAt() {
        Service before = serviceWithTeam(UUID.randomUUID(), UUID.randomUUID(), "svc", UUID.randomUUID());
        UUID newTeam = UUID.randomUUID();
        Instant at = before.updatedAt().plusSeconds(60);

        Service after = before.withTeam(newTeam, at);

        assertThat(after.teamId()).isEqualTo(newTeam);
        assertThat(after.updatedAt()).isEqualTo(at);
        assertThat(after).usingRecursiveComparison().ignoringFields("teamId", "updatedAt").isEqualTo(before);
        assertThat(before.withTeam(null, at).teamId()).isNull();
    }

    // ── checkAccess ───────────────────────────────────────────────────────────

    @Test
    void checkAccessReturnsOneEntryPerIdInRequestOrderFromOneLookup() {
        UUID tenantId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        when(serviceRepository.findAccessible(tenantId, userId, List.of(a, b, c))).thenReturn(Set.of(b));

        Map<UUID, Boolean> result = serviceService.checkAccess(tenantId, userId, List.of(a, b, c));

        assertThat(result).containsExactly(Map.entry(a, false), Map.entry(b, true), Map.entry(c, false));
        verify(serviceRepository).findAccessible(tenantId, userId, List.of(a, b, c));
        verifyNoMoreInteractions(serviceRepository);
        verifyNoInteractions(teamRepository);
    }

    // ── K8s removal ───────────────────────────────────────────────────────────

    @Test
    void removeFromClusterClearsK8sFieldsAndKeepsTheRow() {
        UUID tenantId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Service k8sSvc = k8sService(tenantId, "cart", "shop", teamId);
        when(serviceRepository.findByK8sIdentity(tenantId, "prod", "shop", "cart")).thenReturn(Optional.of(k8sSvc));
        when(serviceRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        serviceService.removeFromCluster(new ServiceRemovedPayload(tenantId, "prod", "shop", "cart"));

        var captor = ArgumentCaptor.forClass(Service.class);
        verify(serviceRepository).save(captor.capture());
        Service saved = captor.getValue();
        assertThat(saved.id()).isEqualTo(k8sSvc.id());
        assertThat(saved.teamId()).isEqualTo(teamId);
        assertThat(saved.source()).isEqualTo("kubernetes");
        assertThat(saved.k8sCluster()).isNull();
        assertThat(saved.k8sNamespace()).isNull();
        assertThat(saved.k8sDeployment()).isNull();
        assertThat(saved.healthEndpoint()).isNull();
        assertThat(saved.healthStatus()).isEqualTo(ServiceHealthStatus.UNKNOWN);
        assertThat(saved.updatedAt()).isAfter(k8sSvc.updatedAt());
        verify(historyRepository).save(any());
        verify(eventProducer).publishUpdated(saved);
        assertThat(audits).singleElement().extracting(AuditEvent::action).isEqualTo("discovery_removed");
    }

    @Test
    void removeFromClusterWithNoMatchingRowDoesNothing() {
        UUID tenantId = UUID.randomUUID();
        when(serviceRepository.findByK8sIdentity(tenantId, "prod", "shop", "gone")).thenReturn(Optional.empty());

        serviceService.removeFromCluster(new ServiceRemovedPayload(tenantId, "prod", "shop", "gone"));

        verify(serviceRepository, never()).save(any());
        verifyNoInteractions(eventProducer, historyRepository);
    }

    @Test
    void reconcileClusterClearsOnlyRowsNotInTheSet() {
        UUID tenantId = UUID.randomUUID();
        Instant observedAt = Instant.now();
        Service present = k8sService(tenantId, "cart", "shop", null);
        Service sameNameOtherNamespace = k8sService(tenantId, "cart", "staging", null);
        Service gone = k8sService(tenantId, "checkout", "shop", null);
        when(serviceRepository.findByK8sCluster(tenantId, "prod", observedAt))
                .thenReturn(List.of(present, sameNameOtherNamespace, gone));
        when(serviceRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        serviceService.reconcileCluster(new ServiceResyncedPayload(tenantId, "prod", observedAt,
                List.of(new ServiceResyncedPayload.PresentService("shop", "cart"))));

        var captor = ArgumentCaptor.forClass(Service.class);
        verify(serviceRepository, times(2)).save(captor.capture());
        assertThat(captor.getAllValues()).extracting(Service::id)
                .containsExactlyInAnyOrder(sameNameOtherNamespace.id(), gone.id());
        assertThat(captor.getAllValues()).allSatisfy(s -> assertThat(s.k8sCluster()).isNull());
    }

    @Test
    void reconcileClusterUsesObservedAtAsTheGuard() {
        UUID tenantId = UUID.randomUUID();
        Instant observedAt = Instant.parse("2026-11-18T10:00:00Z");
        when(serviceRepository.findByK8sCluster(tenantId, "prod", observedAt)).thenReturn(List.of());

        serviceService.reconcileCluster(new ServiceResyncedPayload(tenantId, "prod", observedAt, List.of()));

        verify(serviceRepository).findByK8sCluster(tenantId, "prod", observedAt);
        verify(serviceRepository, never()).save(any());
    }

    private Service k8sService(UUID tenantId, String name, String namespace, UUID teamId) {
        Instant earlier = Instant.now().minusSeconds(600);
        return new Service(UUID.randomUUID(), tenantId, name, null, teamId, null, null, null,
                ServiceHealthStatus.HEALTHY, null, earlier, earlier, null,
                null, null, "kubernetes", null, "prod", namespace, name + "-deploy",
                "http://" + name + "." + namespace + ".svc.cluster.local:8080/health", null, null, null,
                null, null, null, null, null);
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private Service service(UUID tenantId, String name) {
        return service(tenantId, UUID.randomUUID(), name);
    }

    private Service service(UUID tenantId, UUID id, String name) {
        Instant now = Instant.now();
        return new Service(id, tenantId, name, null, null, null, null, null,
                ServiceHealthStatus.UNKNOWN, null, now, now, null,
                null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null);
    }

    private Service serviceWithTeam(UUID tenantId, UUID id, String name, UUID teamId) {
        Instant now = Instant.now();
        return new Service(id, tenantId, name, null, teamId, null, null, null,
                ServiceHealthStatus.UNKNOWN, null, now, now, null,
                null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null);
    }

    private Team team(UUID tenantId, UUID teamId) {
        return team(tenantId, teamId, "team");
    }

    private Team team(UUID tenantId, UUID teamId, String name) {
        Instant now = Instant.now();
        return new Team(teamId, tenantId, name, now, now, null);
    }
}
