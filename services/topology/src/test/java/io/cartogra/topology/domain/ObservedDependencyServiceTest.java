package io.cartogra.topology.domain;

import io.cartogra.common.audit.ActorKind;
import io.cartogra.common.audit.AuditEvent;
import io.cartogra.common.event.UuidV5;
import org.mockito.invocation.InvocationOnMock;
import io.cartogra.topology.repository.ObservedUpsert;
import io.cartogra.topology.infrastructure.kafka.DependencyEventPublisher;
import io.cartogra.topology.config.SpanLinkProperties;
import io.cartogra.topology.domain.exception.UnattributedSpanBatchException;
import io.cartogra.topology.domain.exception.UnattributedSpanBatchException.QuarantineReason;
import io.cartogra.topology.infrastructure.scheduled.DependencyGraphViewRefreshScheduler;
import io.cartogra.topology.repository.DependencyRepository;
import io.cartogra.topology.repository.GraphNodeRepository;
import io.cartogra.topology.repository.EdgePair;
import io.cartogra.topology.repository.MessagingEndpoint;
import io.cartogra.topology.repository.PendingSpanLink;
import io.cartogra.topology.repository.PendingSpanLinkRepository;
import io.cartogra.topology.repository.SpanIntakeStatsRepository;
import io.cartogra.topology.repository.SpanRef;
import io.cartogra.topology.repository.UpsertOutcome;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ObservedDependencyServiceTest {

    private static final UUID TENANT = UUID.randomUUID();
    private static final UUID CHECKOUT = UUID.randomUUID();
    private static final UUID PAYMENTS = UUID.randomUUID();
    private static final UUID LEDGER_DB = UUID.randomUUID();
    private static final UUID NOTIFICATIONS = UUID.randomUUID();

    @Mock GraphNodeRepository graphNodeRepository;
    @Mock DependencyRepository dependencyRepository;
    @Mock PendingSpanLinkRepository pendingSpanLinkRepository;
    @Mock UnresolvedSpanServiceService unresolvedSpanServiceService;
    @Mock DependencyGraphViewRefreshScheduler refreshScheduler;
    @Mock DependencyEventPublisher eventPublisher;
    @Mock SpanIntakeStatsRepository intakeStatsRepository;

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final List<AuditEvent> audits = new ArrayList<>();
    private ObservedDependencyService service;

    @BeforeEach
    void setUp() {
        service = new ObservedDependencyService(graphNodeRepository, dependencyRepository,
                pendingSpanLinkRepository, unresolvedSpanServiceService, refreshScheduler,
                new SpanLinkProperties(Duration.ofHours(24), Duration.ofMinutes(1), 1000, Duration.ofHours(24)), meters,
                new EdgeAuditRecorder(audits::add, graphNodeRepository), eventPublisher,
                intakeStatsRepository);
    }

    @SuppressWarnings("unchecked")
    private List<String> recordedUnknown() {
        ArgumentCaptor<Collection<String>> captor = ArgumentCaptor.forClass(Collection.class);
        verify(unresolvedSpanServiceService).record(eq(TENANT), captor.capture(), any());
        return List.copyOf(captor.getValue());
    }

    @SuppressWarnings("unchecked")
    private List<PendingSpanLink> parked() {
        ArgumentCaptor<Collection<PendingSpanLink>> captor = ArgumentCaptor.forClass(Collection.class);
        verify(pendingSpanLinkRepository).park(eq(TENANT), captor.capture());
        return List.copyOf(captor.getValue());
    }

    private void knownNodes() {
        when(graphNodeRepository.findLiveByLowerNames(eq(TENANT), anyCollection())).thenAnswer(inv -> {
            Collection<String> asked = inv.getArgument(1);
            Map<String, UUID> all = Map.of("checkout", CHECKOUT, "payments", PAYMENTS,
                    "ledger-db", LEDGER_DB, "notifications", NOTIFICATIONS);
            return all.entrySet().stream().filter(e -> asked.contains(e.getKey()))
                    .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        });
    }

    private static SpanObservation client(String service, String spanId, String peerName, String peerHost) {
        return new SpanObservation(service, SpanKind.CLIENT, "trace", spanId, null, peerName, peerHost,
                DependencyProtocol.HTTP, null, null);
    }

    private static SpanObservation server(String service, String spanId, String parent) {
        return new SpanObservation(service, SpanKind.SERVER, "trace", spanId, parent, null, null,
                DependencyProtocol.HTTP, null, null);
    }

    private static SpanObservation db(String service, String peerName, String dbName, String peerHost) {
        return new SpanObservation(service, SpanKind.CLIENT, "trace", "d1", null, peerName, peerHost,
                DependencyProtocol.DB, dbName, null);
    }

    private static SpanObservation messaging(String service, SpanKind kind, String destination) {
        return new SpanObservation(service, kind, "trace", "m1", null, null, null,
                DependencyProtocol.KAFKA, null, destination);
    }

    private double counter(String name, String... tags) {
        return meters.counter(name, tags).count();
    }

    @Test
    void peerServiceResolvesEdgeAndMarksDirtyOnce() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any())).thenAnswer(ObservedDependencyServiceTest::inserted);

        service.ingest(TENANT, List.of(
                client("checkout", "c1", "payments", null),
                client("checkout", "c2", "payments", null)));

        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(CHECKOUT), eq(PAYMENTS),
                eq(DependencyProtocol.HTTP), any(Instant.class));
        verify(refreshScheduler).markDirty();
        verify(eventPublisher).live(any(Dependency.class));
        assertThat(counter("cartogra.spans.edges", "result", "inserted")).isEqualTo(1);
    }

    @Test
    void unchangedUpsertDoesNotMarkDirty() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any())).thenReturn(ObservedUpsert.unchanged());

        service.ingest(TENANT, List.of(client("checkout", "c1", "payments", null)));

        verify(refreshScheduler, never()).markDirty();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void hostThatMatchesACatalogNameResolvesWithoutRecordingUnknown() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any())).thenAnswer(ObservedDependencyServiceTest::refreshed);

        service.ingest(TENANT, List.of(client("checkout", "c1", null, "payments")));

        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(CHECKOUT), eq(PAYMENTS), any(), any());
        assertThat(recordedUnknown()).isEmpty();
    }

    @Test
    void unresolvedPeerServiceIsRecordedAndParkedForFallback() {
        knownNodes();

        service.ingest(TENANT, List.of(
                client("checkout", "c1", "ghost", null),
                client("checkout", "c2", "ghost", null)));

        assertThat(recordedUnknown()).containsExactly("ghost", "ghost");
        assertThat(parked()).hasSize(2);
        verify(refreshScheduler, never()).markDirty();
    }

    @Test
    void ipTargetIsNeverRecordedAsUnknown() {
        knownNodes();

        service.ingest(TENANT, List.of(client("checkout", "c1", null, "10.1.2.3")));

        assertThat(recordedUnknown()).isEmpty();
        assertThat(parked()).hasSize(1);
    }

    @Test
    void unresolvedSourceIsRecordedAndSkipped() {
        knownNodes();

        service.ingest(TENANT, List.of(client("stranger", "c1", "payments", null)));

        assertThat(recordedUnknown()).containsExactly("stranger");
        verify(dependencyRepository, never()).upsertObserved(any(), any(), any(), any(), any());
        assertThat(counter("cartogra.spans.skipped", "reason", "unresolved_source")).isEqualTo(1);
    }

    @Test
    void ingestTouchesIntakeStatsOncePerBatch() {
        knownNodes();

        service.ingest(TENANT, List.of(client("stranger", "c1", "payments", null),
                client("checkout", "c2", "checkout", null)));

        verify(intakeStatsRepository, times(1)).touch(eq(TENANT), any());
    }

    @Test
    void selfCallCreatesNoEdge() {
        knownNodes();

        service.ingest(TENANT, List.of(client("checkout", "c1", "checkout", null)));

        verify(dependencyRepository, never()).upsertObserved(any(), any(), any(), any(), any());
        assertThat(counter("cartogra.spans.skipped", "reason", "self")).isEqualTo(1);
    }

    @Test
    void spanWithoutProtocolIsSkipped() {
        knownNodes();
        var span = new SpanObservation("checkout", SpanKind.CLIENT, "t", "c1", null, "payments", null, null, null, null);

        service.ingest(TENANT, List.of(span));

        verify(dependencyRepository, never()).upsertObserved(any(), any(), any(), any(), any());
        assertThat(counter("cartogra.spans.skipped", "reason", "unsupported_protocol")).isEqualTo(1);
    }

    @Test
    void clientAndServerInSameBatchJoinWithoutTouchingTheTable() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any())).thenAnswer(ObservedDependencyServiceTest::inserted);
        when(pendingSpanLinkRepository.takeServerPartner(any(), any(), any())).thenReturn(Optional.empty());

        service.ingest(TENANT, List.of(
                client("checkout", "c1", null, "10.1.2.3"),
                server("payments", "s1", "c1")));

        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(CHECKOUT), eq(PAYMENTS), any(), any());
        assertThat(parked()).isEmpty();
        assertThat(counter("cartogra.spans.fallback_matched")).isEqualTo(1);
    }

    @Test
    void serverAfterStoredClientJoinsAndDeletesPendingRow() {
        knownNodes();
        UUID rowId = UUID.randomUUID();
        when(pendingSpanLinkRepository.takeClientPartner(TENANT, "trace", "c1")).thenReturn(Optional.of(
                new PendingSpanLink(rowId, TENANT, "trace", "c1", null, SpanKind.CLIENT, "checkout", DependencyProtocol.HTTP,
                        Instant.now().plusSeconds(60))));
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any())).thenAnswer(ObservedDependencyServiceTest::inserted);

        service.ingest(TENANT, List.of(server("payments", "s1", "c1")));

        verify(pendingSpanLinkRepository).takeClientPartner(TENANT, "trace", "c1");
        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(CHECKOUT), eq(PAYMENTS),
                eq(DependencyProtocol.HTTP), any());
    }

    @Test
    void clientAfterStoredServerJoinsAndDeletesPendingRow() {
        knownNodes();
        UUID rowId = UUID.randomUUID();
        when(pendingSpanLinkRepository.takeServerPartner(TENANT, "trace", "c1")).thenReturn(Optional.of(
                new PendingSpanLink(rowId, TENANT, "trace", "s1", "c1", SpanKind.SERVER, "payments", DependencyProtocol.HTTP,
                        Instant.now().plusSeconds(60))));
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any())).thenAnswer(ObservedDependencyServiceTest::inserted);

        service.ingest(TENANT, List.of(client("checkout", "c1", null, "10.1.2.3")));

        verify(pendingSpanLinkRepository).takeServerPartner(TENANT, "trace", "c1");
        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(CHECKOUT), eq(PAYMENTS), any(), any());
    }

    @Test
    void rootServerSpanIsIgnored() {
        knownNodes();

        service.ingest(TENANT, List.of(server("payments", "s1", null)));

        assertThat(parked()).isEmpty();
        verify(dependencyRepository, never()).upsertObserved(any(), any(), any(), any(), any());
    }

    @Test
    void unmatchedServerIsParkedWithTtl() {
        knownNodes();
        when(pendingSpanLinkRepository.takeClientPartner(any(), any(), any())).thenReturn(Optional.empty());

        service.ingest(TENANT, List.of(server("payments", "s1", "c1")));

        List<PendingSpanLink> parked = parked();
        assertThat(parked).singleElement().extracting(PendingSpanLink::kind).isEqualTo(SpanKind.SERVER);
        assertThat(parked.getFirst().expiresAt()).isAfter(Instant.now().plus(Duration.ofMinutes(4)));
    }

    @Test
    void tenantValidation() {
        assertThatThrownBy(() -> service.requireAttributedTenant(null))
                .isInstanceOfSatisfying(UnattributedSpanBatchException.class,
                        e -> assertThat(e.reason()).isEqualTo(QuarantineReason.TENANT_MISSING));
        assertThatThrownBy(() -> service.requireAttributedTenant("  "))
                .isInstanceOf(UnattributedSpanBatchException.class);
        assertThatThrownBy(() -> service.requireAttributedTenant("nope"))
                .isInstanceOfSatisfying(UnattributedSpanBatchException.class,
                        e -> assertThat(e.reason()).isEqualTo(QuarantineReason.TENANT_MALFORMED));
        when(graphNodeRepository.existsLiveForTenant(TENANT)).thenReturn(false);
        assertThatThrownBy(() -> service.requireAttributedTenant(TENANT.toString()))
                .isInstanceOfSatisfying(UnattributedSpanBatchException.class,
                        e -> assertThat(e.reason()).isEqualTo(QuarantineReason.TENANT_UNKNOWN));
        assertThat(counter("cartogra.spans.quarantined", "reason", "tenant_missing")).isEqualTo(2);
    }

    @Test
    void unknownTenantTouchesLastSpanThenQuarantines() {
        when(graphNodeRepository.existsLiveForTenant(TENANT)).thenReturn(false);

        assertThatThrownBy(() -> service.requireAttributedTenant(TENANT.toString()))
                .isInstanceOfSatisfying(UnattributedSpanBatchException.class,
                        e -> assertThat(e.reason()).isEqualTo(QuarantineReason.TENANT_UNKNOWN));

        verify(intakeStatsRepository).touch(eq(TENANT), any(Instant.class));
        assertThat(counter("cartogra.spans.quarantined", "reason", "tenant_unknown")).isEqualTo(1);
    }

    @Test
    void missingOrMalformedTenantDoesNotTouchLastSpan() {
        assertThatThrownBy(() -> service.requireAttributedTenant(null))
                .isInstanceOf(UnattributedSpanBatchException.class);
        assertThatThrownBy(() -> service.requireAttributedTenant("nope"))
                .isInstanceOf(UnattributedSpanBatchException.class);

        verifyNoInteractions(intakeStatsRepository);
    }

    @Test
    void parkedHalfExpiresAfterTwentyFourHours() {
        knownNodes();
        when(pendingSpanLinkRepository.takeServerPartner(any(), any(), any())).thenReturn(Optional.empty());
        Instant before = Instant.now();

        service.ingest(TENANT, List.of(client("checkout", "c1", "unknown-peer", null)));

        Instant after = Instant.now();
        PendingSpanLink link = parked().getFirst();
        assertThat(link.kind()).isEqualTo(SpanKind.CLIENT);
        assertThat(link.expiresAt()).isBetween(before.plus(Duration.ofHours(24)), after.plus(Duration.ofHours(24)));
    }

    @Test
    void knownTenantPasses() {
        when(graphNodeRepository.existsLiveForTenant(TENANT)).thenReturn(true);

        assertThat(service.requireAttributedTenant(TENANT.toString())).isEqualTo(TENANT);
    }

    @Test
    void directlyResolvedBatchNeverLooksUpOrParksPartners() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any())).thenAnswer(ObservedDependencyServiceTest::inserted);

        service.ingest(TENANT, List.of(client("checkout", "c1", "payments", null)));

        verify(pendingSpanLinkRepository, never()).takeServerPartner(any(), any(), any());
        verify(pendingSpanLinkRepository, never()).takeClientPartner(any(), any(), any());
        assertThat(parked()).isEmpty();
    }

    @Test
    void serverSpanOfDirectlyResolvedClientInSameBatchIsNotParked() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any())).thenAnswer(ObservedDependencyServiceTest::inserted);

        service.ingest(TENANT, List.of(
                client("checkout", "c1", "payments", null),
                server("payments", "s1", "c1")));

        verify(pendingSpanLinkRepository, never()).takeClientPartner(any(), any(), any());
        assertThat(parked()).isEmpty();
    }

    @Test
    void directlyResolvedClientDiscardsItsStoredServerHalf() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any())).thenAnswer(ObservedDependencyServiceTest::inserted);
        when(pendingSpanLinkRepository.deleteServerPartners(any(), any())).thenReturn(1);

        service.ingest(TENANT, List.of(client("checkout", "c1", "payments", null)));

        verify(pendingSpanLinkRepository).deleteServerPartners(TENANT, Set.of(new SpanRef("trace", "c1")));
        assertThat(counter("cartogra.spans.pending_discarded")).isEqualTo(1);
    }

    @Test
    void serverBeforeDirectlyResolvedClientInSameBatchIsNotParked() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any())).thenAnswer(ObservedDependencyServiceTest::inserted);
        when(pendingSpanLinkRepository.takeClientPartner(any(), any(), any())).thenReturn(Optional.empty());

        service.ingest(TENANT, List.of(
                server("payments", "s1", "c1"),
                client("checkout", "c1", "payments", null)));

        assertThat(parked()).isEmpty();
        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(CHECKOUT), eq(PAYMENTS), any(), any());
    }

    @Test
    void batchWithoutDirectlyResolvedClientsDiscardsNothing() {
        knownNodes();
        when(pendingSpanLinkRepository.takeClientPartner(any(), any(), any())).thenReturn(Optional.empty());

        service.ingest(TENANT, List.of(server("payments", "s1", "c1")));

        verify(pendingSpanLinkRepository, never()).deleteServerPartners(any(), any());
    }

    @Test
    void peerNameResolvedByFallbackJoinIsNotRecordedAsUnknown() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any())).thenAnswer(ObservedDependencyServiceTest::inserted);
        UUID rowId = UUID.randomUUID();
        when(pendingSpanLinkRepository.takeServerPartner(TENANT, "trace", "c1")).thenReturn(Optional.of(
                new PendingSpanLink(rowId, TENANT, "trace", "s1", "c1", SpanKind.SERVER, "payments", DependencyProtocol.HTTP,
                        Instant.now().plusSeconds(60))));

        service.ingest(TENANT, List.of(client("checkout", "c1", "ghost-alias", null)));

        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(CHECKOUT), eq(PAYMENTS), any(), any());
        assertThat(recordedUnknown()).isEmpty();
    }

    private void nodes(Map<String, UUID> all) {
        when(graphNodeRepository.findLiveByLowerNames(eq(TENANT), anyCollection())).thenAnswer(inv -> {
            Collection<String> asked = inv.getArgument(1);
            return all.entrySet().stream().filter(e -> asked.contains(e.getKey()))
                    .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        });
    }

    private void stubUpsertInserted() {
        when(dependencyRepository.upsertObserved(eq(TENANT), any(), any(), any(), any()))
                .thenAnswer(ObservedDependencyServiceTest::inserted);
    }

    private static SpanObservation brokerSpan(String service, SpanKind kind, String host) {
        return new SpanObservation(service, kind, "trace", "k1", null, null, host,
                DependencyProtocol.KAFKA, null, "t1");
    }

    @Test
    void fqdnHostResolvesByItsFirstLabel() {
        UUID registry = UUID.randomUUID();
        UUID postgres = UUID.randomUUID();
        nodes(Map.of("registry", registry, "postgres", postgres));
        stubUpsertInserted();

        service.ingest(TENANT, List.of(db("registry", null, null, "postgres.cartogra.svc.cluster.local")));

        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(registry), eq(postgres),
                eq(DependencyProtocol.DB), any());
    }

    @Test
    void fullHostWinsOverItsFirstLabel() {
        UUID registry = UUID.randomUUID();
        UUID postgres = UUID.randomUUID();
        UUID full = UUID.randomUUID();
        nodes(Map.of("registry", registry, "postgres", postgres, "postgres.db", full));
        stubUpsertInserted();

        service.ingest(TENANT, List.of(db("registry", null, null, "postgres.db")));

        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(registry), eq(full),
                eq(DependencyProtocol.DB), any());
    }

    @Test
    void ipAddressNeverResolvesByALabel() {
        UUID registry = UUID.randomUUID();
        nodes(Map.of("registry", registry, "10", UUID.randomUUID(), "fe80", UUID.randomUUID()));

        service.ingest(TENANT, List.of(
                client("registry", "c1", null, "10.0.0.5"),
                client("registry", "c2", null, "fe80::1")));

        verify(dependencyRepository, never()).upsertObserved(any(), any(), any(), any(), any());
    }

    @Test
    void dbHostWinsOverDatabaseName() {
        UUID registry = UUID.randomUUID();
        UUID postgres = UUID.randomUUID();
        UUID repo = UUID.randomUUID();
        nodes(Map.of("registry", registry, "postgres", postgres, "cartogra", repo));
        stubUpsertInserted();

        service.ingest(TENANT, List.of(db("registry", null, "cartogra", "postgres")));

        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(registry), eq(postgres),
                eq(DependencyProtocol.DB), any());
        verify(dependencyRepository, never()).upsertObserved(any(), any(), eq(repo), any(), any());
    }

    @Test
    void kafkaClientGetsBrokerEdgeAndKeepsItsEndpoint() {
        UUID registry = UUID.randomUUID();
        UUID kafka = UUID.randomUUID();
        nodes(Map.of("registry", registry, "kafka", kafka));
        stubUpsertInserted();
        when(pendingSpanLinkRepository.joinMessagingEndpoints(eq(TENANT), anyCollection(), any()))
                .thenAnswer(inv -> new java.util.HashSet<MessagingEndpoint>(inv.getArgument(1)));

        service.ingest(TENANT, List.of(brokerSpan("registry", SpanKind.PRODUCER, "kafka")));

        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(registry), eq(kafka),
                eq(DependencyProtocol.KAFKA), any());
        verify(pendingSpanLinkRepository).joinMessagingEndpoints(eq(TENANT),
                eq(java.util.Set.of(new MessagingEndpoint("t1", SpanKind.PRODUCER, "registry"))), any());
    }

    @Test
    void unknownBrokerIsDroppedAndCounted() {
        nodes(Map.of("registry", CHECKOUT));
        when(pendingSpanLinkRepository.joinMessagingEndpoints(eq(TENANT), anyCollection(), any()))
                .thenAnswer(inv -> new java.util.HashSet<MessagingEndpoint>(inv.getArgument(1)));

        service.ingest(TENANT, List.of(brokerSpan("registry", SpanKind.CONSUMER, "broker-x")));

        verify(dependencyRepository, never()).upsertObserved(any(), any(), any(), any(), any());
        assertThat(counter("cartogra.spans.skipped", "reason", "unresolved_broker")).isEqualTo(1);
        verify(unresolvedSpanServiceService).record(eq(TENANT), eq(List.of()), any());
    }

    @Test
    void dbSpanResolvedByDbNamespaceCreatesDbEdge() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any())).thenAnswer(ObservedDependencyServiceTest::inserted);

        service.ingest(TENANT, List.of(db("payments", null, "ledger-db", "10.0.0.9")));

        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(PAYMENTS), eq(LEDGER_DB),
                eq(DependencyProtocol.DB), any());
    }

    @Test
    void dbSpanPrefersPeerServiceOverDbNamespaceAndHost() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any())).thenAnswer(ObservedDependencyServiceTest::inserted);

        service.ingest(TENANT, List.of(db("payments", "notifications", "ledger-db", "checkout")));

        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(PAYMENTS), eq(NOTIFICATIONS),
                eq(DependencyProtocol.DB), any());
        verify(dependencyRepository, times(1)).upsertObserved(any(), any(), any(), any(), any());
    }

    @Test
    void dbSpanFallsBackToHostWhenNamesDoNotResolve() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any())).thenAnswer(ObservedDependencyServiceTest::inserted);

        service.ingest(TENANT, List.of(db("payments", "pg-main", "app", "ledger-db")));

        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(PAYMENTS), eq(LEDGER_DB),
                eq(DependencyProtocol.DB), any());
    }

    @Test
    void unmatchedDbIsDroppedWithoutParkingOrRecording() {
        knownNodes();

        service.ingest(TENANT, List.of(db("payments", "pg-main", "app", "10.0.0.9")));

        verify(dependencyRepository, never()).upsertObserved(any(), any(), any(), any(), any());
        assertThat(parked()).isEmpty();
        assertThat(recordedUnknown()).isEmpty();
        assertThat(counter("cartogra.spans.skipped", "reason", "unresolved_db")).isEqualTo(1);
    }

    @Test
    void producerJoinsStoredConsumersOnDestination() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any())).thenAnswer(ObservedDependencyServiceTest::inserted);
        when(pendingSpanLinkRepository.joinMessagingEndpoints(eq(TENANT), any(), any())).thenReturn(Set.of(
                new MessagingEndpoint("orders", SpanKind.PRODUCER, "payments"),
                new MessagingEndpoint("orders", SpanKind.CONSUMER, "notifications"),
                new MessagingEndpoint("orders", SpanKind.CONSUMER, "checkout")));

        service.ingest(TENANT, List.of(
                messaging("payments", SpanKind.PRODUCER, "orders"),
                messaging("Payments", SpanKind.PRODUCER, "orders")));

        verify(pendingSpanLinkRepository).joinMessagingEndpoints(eq(TENANT),
                eq(Set.of(new MessagingEndpoint("orders", SpanKind.PRODUCER, "payments"))), any());
        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(PAYMENTS), eq(NOTIFICATIONS),
                eq(DependencyProtocol.TOPIC), any());
        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(PAYMENTS), eq(CHECKOUT),
                eq(DependencyProtocol.TOPIC), any());
    }

    @Test
    void messagingRowsGetTheMessagingTtl() {
        knownNodes();

        service.ingest(TENANT, List.of(messaging("notifications", SpanKind.CONSUMER, "orders")));

        var captor = ArgumentCaptor.forClass(Instant.class);
        verify(pendingSpanLinkRepository).joinMessagingEndpoints(eq(TENANT), any(), captor.capture());
        assertThat(captor.getValue()).isAfter(Instant.now().plus(Duration.ofHours(23)));
        verify(dependencyRepository, never()).upsertObserved(any(), any(), any(), any(), any());
    }

    @Test
    void storedPairsOnOtherDestinationsOrWithoutABatchSideAreNotJoined() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any())).thenAnswer(ObservedDependencyServiceTest::inserted);
        when(pendingSpanLinkRepository.joinMessagingEndpoints(eq(TENANT), any(), any())).thenReturn(Set.of(
                new MessagingEndpoint("orders", SpanKind.PRODUCER, "checkout"),
                new MessagingEndpoint("orders", SpanKind.CONSUMER, "ledger-db"),
                new MessagingEndpoint("orders", SpanKind.CONSUMER, "notifications")));

        service.ingest(TENANT, List.of(messaging("notifications", SpanKind.CONSUMER, "orders")));

        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(CHECKOUT), eq(NOTIFICATIONS),
                eq(DependencyProtocol.TOPIC), any());
        verify(dependencyRepository, times(1)).upsertObserved(any(), any(), any(), any(), any());
    }

    @Test
    void serviceProducingAndConsumingItsOwnTopicCreatesNoEdge() {
        knownNodes();
        when(pendingSpanLinkRepository.joinMessagingEndpoints(eq(TENANT), any(), any())).thenAnswer(
                inv -> Set.copyOf(inv.<Collection<MessagingEndpoint>>getArgument(1)));

        service.ingest(TENANT, List.of(
                messaging("payments", SpanKind.PRODUCER, "orders"),
                messaging("payments", SpanKind.CONSUMER, "orders")));

        verify(dependencyRepository, never()).upsertObserved(any(), any(), any(), any(), any());
        assertThat(counter("cartogra.spans.skipped", "reason", "self")).isEqualTo(1);
    }

    @Test
    void topicJoinRemovesTheObservedKafkaTwinAndWritesRemovedEvent() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any()))
                .thenAnswer(ObservedDependencyServiceTest::inserted);
        when(pendingSpanLinkRepository.joinMessagingEndpoints(eq(TENANT), any(), any())).thenReturn(Set.of(
                new MessagingEndpoint("orders", SpanKind.PRODUCER, "checkout"),
                new MessagingEndpoint("orders", SpanKind.CONSUMER, "payments")));
        Dependency twin = new Dependency(UUID.randomUUID(), TENANT, CHECKOUT, PAYMENTS, DependencyType.OBSERVED,
                DependencyProtocol.KAFKA, null, Instant.now(), Instant.now(), Instant.now());
        when(dependencyRepository.softDeleteObservedPairs(eq(TENANT), anyCollection(), eq(DependencyProtocol.KAFKA)))
                .thenReturn(List.of(twin));

        service.ingest(TENANT, List.of(messaging("payments", SpanKind.CONSUMER, "orders")));

        verify(dependencyRepository).softDeleteObservedPairs(TENANT,
                List.of(new EdgePair(CHECKOUT, PAYMENTS)), DependencyProtocol.KAFKA);
        verify(eventPublisher).removed(List.of(twin));
        verify(dependencyRepository).upsertObserved(eq(TENANT), eq(CHECKOUT), eq(PAYMENTS),
                eq(DependencyProtocol.TOPIC), any());
        verify(dependencyRepository, never()).softDelete(any(), any());
        verify(dependencyRepository, never()).softDeleteDeclaredPair(any(), any(), any());
        AuditEvent removedAudit = audits.stream().filter(a -> a.action().equals("removed")).findFirst().orElseThrow();
        assertThat(removedAudit.entityId()).isEqualTo(UuidV5.fromNames(TENANT.toString(), CHECKOUT.toString(),
                PAYMENTS.toString(), "kafka"));
        assertThat(removedAudit.actorKind()).isEqualTo(ActorKind.SYSTEM);
        assertThat(removedAudit.payload()).containsEntry("protocol", "kafka").containsEntry("replacedBy", "topic");
    }

    @Test
    void topicJoinWithoutKafkaTwinWritesNoRemovedEvent() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any()))
                .thenAnswer(ObservedDependencyServiceTest::inserted);
        when(pendingSpanLinkRepository.joinMessagingEndpoints(eq(TENANT), any(), any())).thenReturn(Set.of(
                new MessagingEndpoint("orders", SpanKind.PRODUCER, "checkout"),
                new MessagingEndpoint("orders", SpanKind.CONSUMER, "payments")));
        when(dependencyRepository.softDeleteObservedPairs(eq(TENANT), anyCollection(), eq(DependencyProtocol.KAFKA)))
                .thenReturn(List.of());

        service.ingest(TENANT, List.of(messaging("payments", SpanKind.CONSUMER, "orders")));

        verify(eventPublisher, never()).removed(anyCollection());
    }

    @Test
    void batchWithoutMessagingSpansDoesNotLookForKafkaTwins() {
        knownNodes();
        when(dependencyRepository.upsertObserved(any(), any(), any(), any(), any()))
                .thenAnswer(ObservedDependencyServiceTest::inserted);

        service.ingest(TENANT, List.of(client("checkout", "c1", "payments", null)));

        verify(dependencyRepository, never()).softDeleteObservedPairs(any(), anyCollection(), any());
    }

    private static ObservedUpsert inserted(InvocationOnMock inv) {
        return new ObservedUpsert(UpsertOutcome.INSERTED, observedEdge(inv));
    }

    private static ObservedUpsert refreshed(InvocationOnMock inv) {
        return new ObservedUpsert(UpsertOutcome.REFRESHED, observedEdge(inv));
    }

    private static Dependency observedEdge(InvocationOnMock inv) {
        Instant now = inv.getArgument(4);
        return new Dependency(UUID.randomUUID(), inv.getArgument(0), inv.getArgument(1), inv.getArgument(2),
                DependencyType.OBSERVED, inv.getArgument(3), null, now, now, null);
    }
}
