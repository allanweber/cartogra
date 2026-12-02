package io.cartogra.registry.domain;

import io.cartogra.common.audit.AuditEvent;
import io.cartogra.common.audit.AuditEventPort;
import io.cartogra.common.identity.Actor;
import io.cartogra.registry.repository.ApiKeyRepository;
import io.cartogra.web.lock.AdvisoryLockRepository;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApiKeyServiceTest {

    @Test
    void keyFormatAndHash() {
        String key = ApiKeyService.generateKey();

        assertThat(key).startsWith("cgk_");
        assertThat(key.substring(4)).matches("[A-Za-z0-9_-]{43}");
        assertThat(ApiKeyService.displayPrefix(key)).isEqualTo(key.substring(0, 12));
        assertThat(ApiKeyService.hash(key)).matches("[0-9a-f]{64}").isEqualTo(ApiKeyService.hash(key));
        assertThat(ApiKeyService.generateKey()).isNotEqualTo(key);
        assertThat(ApiKeyService.hash("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void statusFollowsTimestamps() {
        Instant now = Instant.now();
        assertThat(key(null, null).statusAt(now)).isEqualTo(ApiKeyStatus.ACTIVE);
        assertThat(key(now.plusSeconds(60), null).statusAt(now)).isEqualTo(ApiKeyStatus.ACTIVE);
        assertThat(key(now, null).statusAt(now)).isEqualTo(ApiKeyStatus.EXPIRED);
        assertThat(key(now.minusSeconds(1), now.minusSeconds(5)).statusAt(now)).isEqualTo(ApiKeyStatus.REVOKED);
    }

    @Test
    void unknownScopeIsRejected() {
        assertThat(ApiKeyScope.parse("ci:check")).isEqualTo(ApiKeyScope.CI_CHECK);
        assertThatThrownBy(() -> ApiKeyScope.parse("admin")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void listClampsLimit() {
        ApiKeyRepository repository = mock(ApiKeyRepository.class);
        UUID tenant = UUID.randomUUID();
        when(repository.findAll(eq(tenant), isNull(), anyInt(), anyInt())).thenReturn(List.of());
        ApiKeyService service = new ApiKeyService(repository, null, null, null);

        var big = service.list(tenant, null, 100_000, -5);
        var small = service.list(tenant, null, 0, 10);

        assertThat(big.limit()).isEqualTo(200);
        assertThat(big.offset()).isZero();
        assertThat(small.limit()).isEqualTo(1);
        verify(repository).findAll(tenant, null, 200, 0);
        verify(repository).findAll(tenant, null, 1, 10);
    }

    @Test
    void createsSpansWriteKey() {
        ApiKeyRepository repository = mock(ApiKeyRepository.class);
        PlanLimitService plans = mock(PlanLimitService.class);
        AdvisoryLockRepository locks = mock(AdvisoryLockRepository.class);
        AuditEventPort audit = mock(AuditEventPort.class);
        UUID tenant = UUID.randomUUID();
        Actor admin = Actor.admin(UUID.randomUUID());
        when(locks.tryAcquireLock(org.mockito.ArgumentMatchers.anyLong())).thenReturn(true);
        when(plans.getLimits(tenant)).thenReturn(new PlanLimits(10, 1, 1, 10, 20));
        when(repository.countActive(tenant)).thenReturn(3L);
        when(repository.insert(any(ApiKey.class))).thenAnswer(i -> i.getArgument(0));
        ApiKeyService service = new ApiKeyService(repository, plans, locks, audit);

        CreatedApiKey created = service.create(tenant, admin, "ledger-service", List.of("spans:write"), null);

        assertThat(created.apiKey().scopes()).containsExactly("spans:write");
        assertThat(created.apiKey().keyHash()).isEqualTo(ApiKeyService.hash(created.key()));
        ArgumentCaptor<AuditEvent> event = ArgumentCaptor.forClass(AuditEvent.class);
        verify(audit).record(event.capture());
        assertThat(event.getValue().action()).isEqualTo("created");
    }

    private static ApiKey key(Instant expiresAt, Instant revokedAt) {
        Instant t = Instant.now();
        return new ApiKey(UUID.randomUUID(), UUID.randomUUID(), "n", "h", "cgk_abcdefgh", List.of("ci:check"),
                expiresAt, revokedAt, null, UUID.randomUUID(), t, t);
    }
}
