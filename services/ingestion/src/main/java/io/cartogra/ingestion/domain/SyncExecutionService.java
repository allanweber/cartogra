package io.cartogra.ingestion.domain;

import io.cartogra.common.event.SyncCommandPayload;
import io.cartogra.ingestion.infrastructure.k8s.CredentialEncryptor;
import io.cartogra.ingestion.repository.ScmConnectionRepository;
import io.cartogra.ingestion.infrastructure.scm.ScmProvider;
import io.cartogra.ingestion.domain.exception.ScmProviderException;
import io.cartogra.ingestion.repository.SyncJobRepository;
import io.cartogra.ingestion.infrastructure.kafka.OwnershipResolvedProducer;
import io.cartogra.ingestion.infrastructure.kafka.ServiceChangedProducer;
import io.cartogra.ingestion.infrastructure.kafka.SpecDiscoveredProducer;
import io.cartogra.ingestion.infrastructure.kafka.SyncResultProducer;
import io.opentelemetry.context.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Executes a sync command end-to-end: list repos, detect tech stack, publish
 * service.discovered + spec.discovered + ownership.resolved events, and record the outcome back
 * onto the originating {@code scm_connections} row (closing the feedback loop).
 */
@Service
public class SyncExecutionService {

    private static final Logger log = LoggerFactory.getLogger(SyncExecutionService.class);

    private static final String STATUS_SUCCESS = "SUCCESS";
    private static final String STATUS_FAILED = "FAILED";
    private static final TypeReference<Map<String, Object>> CONFIG_MAP_TYPE = new TypeReference<>() {};

    private final Map<String, ScmProvider> providers;
    private final SyncJobRepository syncJobRepository;
    private final ScmConnectionRepository scmConnectionRepository;
    private final SyncResultProducer resultProducer;
    private final OwnershipResolvedProducer ownershipProducer;
    private final TechStackDetector techStackDetector;
    private final ServiceChangedProducer serviceChangedProducer;
    private final CredentialEncryptor credentialEncryptor;
    private final ObjectMapper objectMapper;
    private final IngestionAuditRecorder auditRecorder;
    private final SpecPathService specPathService;
    private final MonorepoServiceService monorepoServiceService;
    private final SpecDiscoverer specDiscoverer;
    private final SpecDiscoveredProducer specDiscoveredProducer;

    public SyncExecutionService(
            List<ScmProvider> providers,
            SyncJobRepository syncJobRepository,
            ScmConnectionRepository scmConnectionRepository,
            SyncResultProducer resultProducer,
            OwnershipResolvedProducer ownershipProducer,
            TechStackDetector techStackDetector,
            ServiceChangedProducer serviceChangedProducer,
            CredentialEncryptor credentialEncryptor,
            ObjectMapper objectMapper,
            IngestionAuditRecorder auditRecorder,
            SpecPathService specPathService,
            MonorepoServiceService monorepoServiceService,
            SpecDiscoverer specDiscoverer,
            SpecDiscoveredProducer specDiscoveredProducer) {
        this.providers = providers.stream()
                .collect(Collectors.toMap(ScmProvider::providerType, Function.identity()));
        this.syncJobRepository = syncJobRepository;
        this.scmConnectionRepository = scmConnectionRepository;
        this.resultProducer = resultProducer;
        this.ownershipProducer = ownershipProducer;
        this.techStackDetector = techStackDetector;
        this.serviceChangedProducer = serviceChangedProducer;
        this.credentialEncryptor = credentialEncryptor;
        this.objectMapper = objectMapper;
        this.auditRecorder = auditRecorder;
        this.specPathService = specPathService;
        this.monorepoServiceService = monorepoServiceService;
        this.specDiscoverer = specDiscoverer;
        this.specDiscoveredProducer = specDiscoveredProducer;
    }

    public Optional<SyncJob> execute(SyncCommandPayload command) {
        // The Kafka payload carries only an id (plan 013 — never ship secrets over Kafka), so
        // fetch-and-decrypt the connection's config from the source of truth at execution time.
        // The connection may have been deleted between publish and consume; skip gracefully.
        Optional<ScmConnection> connectionOpt =
                scmConnectionRepository.findById(command.tenantId(), command.connectionId());
        if (connectionOpt.isEmpty()) {
            log.warn("Skipping sync command: connection={} (tenant={}) no longer exists",
                    command.connectionId(), command.tenantId());
            return Optional.empty();
        }
        ScmConnection connection = connectionOpt.get();

        var running = syncJobRepository.findRunningForConnection(command.tenantId(), command.connectionId());
        if (running.isPresent()) {
            log.warn("Dropping duplicate sync command: a RUNNING job already exists for connection={}",
                    command.connectionId());
            return Optional.of(running.get());
        }

        SyncJob job = syncJobRepository.save(
                SyncJob.create(command.tenantId(), command.connectionId(), command.providerType()));
        syncJobRepository.markRunning(job.id());

        ScmProvider provider = providers.get(command.providerType());
        if (provider == null) {
            String msg = "No provider registered for type: " + command.providerType();
            syncJobRepository.markFailed(job.id(), msg);
            resultProducer.publishFailure(job, msg);
            recordResult(command, STATUS_FAILED, msg, 0);
            throw new ScmProviderException(command.providerType(), msg);
        }

        ScmConnectionConfig connectionConfig = new ScmConnectionConfig(
                command.connectionId(),
                command.tenantId(),
                command.providerType(),
                decryptSecrets(connection.config())
        );

        try {
            List<ScmRepository> repositories = provider.listRepositories(connectionConfig);
            List<ScmRepository> active = repositories.stream().filter(r -> !r.archived()).toList();
            List<String> specProbeOrder = specPathService.probeOrder(command.tenantId());
            Map<String, List<MonorepoService>> monorepoServices =
                    monorepoServiceService.byRepository(command.tenantId());

            // Each repo does ~10 blocking SCM API calls (tech-stack detection, last commit,
            // CODEOWNERS); virtual threads let a sync of many repos run in parallel instead
            // of paying that cost serially, repo by repo.
            try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Future<?>> futures = active.stream()
                        .<Future<?>>map(repo -> executor.submit(Context.current().wrap(
                                () -> processRepo(command, provider, connectionConfig, repo, specProbeOrder,
                                        monorepoServices.get(MonorepoServiceService.repositoryKey(repo.fullPath()))))))
                        .toList();
                for (Future<?> future : futures) {
                    try {
                        future.get();
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new ScmProviderException(command.providerType(), "Sync interrupted", ie);
                    } catch (ExecutionException ee) {
                        switch (ee.getCause()) {
                            case ScmProviderException spe -> throw spe;
                            case RuntimeException re -> throw re;
                            case Throwable t -> throw new ScmProviderException(
                                    command.providerType(), "Unexpected error during sync", t);
                        }
                    }
                }
            }

            int count = active.size();
            syncJobRepository.markCompleted(job.id(), count);
            resultProducer.publishSuccess(job, count);
            recordResult(command, STATUS_SUCCESS, null, count);
            log.info("Sync completed for connection={} repos={}", command.connectionId(), count);
            return Optional.of(syncJobRepository.findById(command.tenantId(), job.id()).orElse(job));
        } catch (ScmProviderException ex) {
            log.error("Sync failed for connection={}: {}", command.connectionId(), ex.getMessage());
            syncJobRepository.markFailed(job.id(), ex.getMessage());
            resultProducer.publishFailure(job, ex.getMessage());
            recordResult(command, STATUS_FAILED, ex.getMessage(), 0);
            throw ex;
        } catch (Exception ex) {
            String msg = "Unexpected error during sync: " + ex.getMessage();
            log.error(msg, ex);
            syncJobRepository.markFailed(job.id(), msg);
            resultProducer.publishFailure(job, msg);
            recordResult(command, STATUS_FAILED, msg, 0);
            throw new ScmProviderException(command.providerType(), msg, ex);
        }
    }

    private void processRepo(SyncCommandPayload command, ScmProvider provider,
                              ScmConnectionConfig connectionConfig, ScmRepository repo,
                              List<String> specProbeOrder, List<MonorepoService> folders) {
        if (folders != null && !folders.isEmpty()) {
            processFolders(command, provider, connectionConfig, repo, specProbeOrder, folders);
            return;
        }
        try {
            List<String> techStack = techStackDetector.detect(provider, connectionConfig, repo);
            Optional<CommitInfo> commit = provider.getLastCommit(connectionConfig, repo);
            var payload = new ServiceDiscoveredPayload(
                    command.tenantId(),
                    command.connectionId(),
                    command.providerType(),
                    repo.fullPath(),
                    repo.name(),
                    repo.description(),
                    repo.repositoryUrl(),
                    repo.defaultBranch(),
                    null, null, null,
                    techStack,
                    "UNKNOWN",
                    null,
                    commit.map(CommitInfo::committedAt).orElse(null),
                    commit.map(CommitInfo::sha).orElse(null)
            );
            serviceChangedProducer.publishDiscovered(payload);
        } catch (Exception ex) {
            log.warn("Failed to publish service.discovered for repo={}: {}", repo.fullPath(), ex.getMessage());
        }
        try {
            specDiscoverer.discover(provider, connectionConfig, repo, specProbeOrder)
                    .ifPresent(spec -> specDiscoveredProducer.publish(
                            command.tenantId(), command.connectionId(), repo.fullPath(), spec));
        } catch (Exception ex) {
            log.warn("Failed to publish spec.discovered for repo={}: {}", repo.fullPath(), ex.getMessage());
        }
        OwnershipMap ownership = provider.resolveOwnership(connectionConfig, repo);
        ownershipProducer.publish(command.tenantId(), command.connectionId(), repo, ownership);
    }

    private void processFolders(SyncCommandPayload command, ScmProvider provider,
                                ScmConnectionConfig connectionConfig, ScmRepository repo,
                                List<String> specProbeOrder, List<MonorepoService> folders) {
        Optional<CommitInfo> commit = Optional.empty();
        try {
            commit = provider.getLastCommit(connectionConfig, repo);
        } catch (Exception ex) {
            log.warn("Failed to read the last commit of repo={}: {}", repo.fullPath(), ex.getMessage());
        }
        OwnershipMap repositoryOwnership = provider.resolveOwnership(connectionConfig, repo);
        for (MonorepoService folder : folders) {
            try {
                var payload = new ServiceDiscoveredPayload(
                        command.tenantId(),
                        command.connectionId(),
                        command.providerType(),
                        folder.externalId(),
                        folder.serviceName(),
                        null,
                        repo.repositoryUrl(),
                        repo.defaultBranch(),
                        null, null, null,
                        techStackDetector.detect(provider, connectionConfig, repo, folder.folder()),
                        "UNKNOWN",
                        null,
                        commit.map(CommitInfo::committedAt).orElse(null),
                        commit.map(CommitInfo::sha).orElse(null)
                );
                serviceChangedProducer.publishDiscovered(payload);
            } catch (Exception ex) {
                log.warn("Failed to publish service.discovered for folder={}: {}", folder.externalId(), ex.getMessage());
            }
            try {
                specDiscoverer.discover(provider, connectionConfig, repo, folder.specProbeOrder(specProbeOrder))
                        .ifPresent(spec -> specDiscoveredProducer.publish(
                                command.tenantId(), command.connectionId(), folder.externalId(), spec));
            } catch (Exception ex) {
                log.warn("Failed to publish spec.discovered for folder={}: {}", folder.externalId(), ex.getMessage());
            }
            ownershipProducer.publish(command.tenantId(), command.connectionId(), folder.externalId(),
                    FolderOwnership.forFolder(command.providerType(), repositoryOwnership, folder.folder()));
        }
    }

    /**
     * Parses the connection's {@code config} JSON (fetched fresh from {@link ScmConnectionRepository}
     * at execution time — plan 013 stopped shipping it over Kafka) and decrypts any
     * {@link ScmConnectionService#SECRET_KEYS} value, which is still ciphertext at rest, before
     * handing the config to a {@link ScmProvider} REST client.
     */
    private Map<String, Object> decryptSecrets(String rawConfig) {
        Map<String, Object> decrypted = new LinkedHashMap<>(objectMapper.readValue(rawConfig, CONFIG_MAP_TYPE));
        for (String key : ScmConnectionService.SECRET_KEYS) {
            if (decrypted.get(key) instanceof String s) {
                decrypted.put(key, credentialEncryptor.decrypt(s));
            }
        }
        return decrypted;
    }

    /** Best-effort feedback write and audit; a stale connection row must not fail the sync. */
    private void recordResult(SyncCommandPayload command, String status, String error, int repositoriesSynced) {
        try {
            scmConnectionRepository.updateSyncResult(command.connectionId(), status, error, Instant.now());
        } catch (Exception ex) {
            log.warn("Failed to record sync result for connection={}: {}", command.connectionId(), ex.getMessage());
        }
        auditRecorder.syncFinished(command.tenantId(), command.connectionId(), command.providerType(),
                STATUS_SUCCESS.equals(status), repositoriesSynced, error);
    }
}
