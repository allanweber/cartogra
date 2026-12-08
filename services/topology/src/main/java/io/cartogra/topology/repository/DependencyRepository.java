package io.cartogra.topology.repository;

import io.cartogra.topology.domain.Dependency;
import io.cartogra.topology.domain.DependencyProtocol;
import io.cartogra.topology.domain.DependencyType;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DependencyRepository {

    Optional<Dependency> findById(UUID tenantId, UUID id);

    List<Dependency> findAll(UUID tenantId, DependencyFilter filter, int limit, int offset);

    long count(UUID tenantId, DependencyFilter filter);

    /** Live observed edges of the tenant, in one query. */
    long countObserved(UUID tenantId);

    /** Every non-deleted edge touching a service, either as source or target. */
    List<Dependency> findByService(UUID tenantId, UUID serviceId);

    Dependency save(Dependency dependency);

    void softDelete(UUID tenantId, UUID id);

    /** Soft-deletes every edge (declared or observed) touching a service — used on service.deleted. Returns them. */
    List<Dependency> softDeleteAllForService(UUID tenantId, UUID serviceId);

    /**
     * Looks up the edge identity used for observed-edge upserts: same tenant, source, target,
     * type, and protocol. Distinct protocols between the same two services are distinct edges.
     */
    Optional<Dependency> findByEdgeIdentity(UUID tenantId, UUID sourceServiceId, UUID targetServiceId,
            DependencyType type, DependencyProtocol protocol);

    /**
     * Inserts an observed edge or refreshes {@code last_seen_at} on the existing one. The refresh
     * is throttled: it only happens when the stored value is more than a minute older than
     * {@code seenAt}, otherwise the outcome is {@link UpsertOutcome#UNCHANGED}.
     */
    ObservedUpsert upsertObserved(UUID tenantId, UUID sourceServiceId, UUID targetServiceId,
            DependencyProtocol protocol, Instant seenAt);

    /**
     * Distinct live source/target pairs of one edge type, protocol collapsed. {@code lastActiveAt}
     * is the newest {@code last_seen_at} (falling back to {@code created_at}) across the pair's edges.
     */
    List<EdgePairStat> findLivePairs(UUID tenantId, DependencyType type);

    boolean existsLive(UUID tenantId, DependencyType type);

    List<DependencyProtocol> findLiveProtocols(UUID tenantId, UUID sourceServiceId, UUID targetServiceId,
            DependencyType type);

    /**
     * Inserts a live declared edge of the pair for each of {@code protocols} not declared yet, in one statement.
     * Returns the inserted edges.
     */
    List<Dependency> declareMissing(UUID tenantId, UUID sourceServiceId, UUID targetServiceId,
            List<DependencyProtocol> protocols, Instant now);

    /** Soft-deletes every live declared edge of the pair, whatever its protocol. Returns the removed edges. */
    List<Dependency> softDeleteDeclaredPair(UUID tenantId, UUID sourceServiceId, UUID targetServiceId);

    /**
     * Soft-deletes, in one statement, the live observed edges of {@code protocol} for each of the pairs.
     * Declared edges do not change. Returns the removed edges.
     */
    List<Dependency> softDeleteObservedPairs(UUID tenantId, Collection<EdgePair> pairs, DependencyProtocol protocol);
}
