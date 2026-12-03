package io.cartogra.ingestion.domain;

import io.cartogra.common.identity.Actor;
import io.cartogra.common.identity.Roles;
import io.cartogra.ingestion.api.dto.MonorepoServiceDto;
import io.cartogra.ingestion.api.dto.MonorepoServicesRequest;
import io.cartogra.ingestion.domain.exception.InvalidMonorepoServicesException;
import io.cartogra.ingestion.repository.MonorepoServiceRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** The monorepo services of each tenant: a folder of a repository that is one service in the catalog. */
@Service
public class MonorepoServiceService {

    static final int MAX_ROWS = 50;
    static final int MAX_PATH_LENGTH = 256;
    static final int MAX_NAME_LENGTH = 128;
    private static final Pattern GLOB_CHARACTERS = Pattern.compile("[*?\\[\\]{}]");

    private final MonorepoServiceRepository repository;
    private final IngestionAuditRecorder auditRecorder;

    public MonorepoServiceService(MonorepoServiceRepository repository, IngestionAuditRecorder auditRecorder) {
        this.repository = repository;
        this.auditRecorder = auditRecorder;
    }

    public List<MonorepoService> get(UUID tenantId) {
        return repository.findAll(tenantId);
    }

    /** The rows of the tenant by repository, with the repository in lower case as the key. One query for a sync. */
    public Map<String, List<MonorepoService>> byRepository(UUID tenantId) {
        Map<String, List<MonorepoService>> byRepository = new LinkedHashMap<>();
        for (MonorepoService row : repository.findAll(tenantId)) {
            byRepository.computeIfAbsent(repositoryKey(row.repository()), _ -> new ArrayList<>()).add(row);
        }
        return byRepository;
    }

    public static String repositoryKey(String repository) {
        return repository.toLowerCase(Locale.ROOT);
    }

    @PreAuthorize(Roles.ADMIN_ONLY)
    @Transactional
    public List<MonorepoService> update(UUID tenantId, Actor actor, MonorepoServicesRequest request) {
        List<MonorepoService> services = validate(request.services());
        List<MonorepoService> before = repository.findAll(tenantId);
        repository.replaceAll(tenantId, services);
        auditRecorder.monorepoServicesUpdated(actor, tenantId, before, services);
        return services;
    }

    static List<MonorepoService> validate(List<MonorepoServiceDto> requested) {
        if (requested == null) {
            throw new InvalidMonorepoServicesException("Validation failed", Map.of("services", "must not be null"));
        }
        if (requested.size() > MAX_ROWS) {
            throw new InvalidMonorepoServicesException("Validation failed",
                    Map.of("services", "must have " + MAX_ROWS + " rows or fewer"));
        }
        Map<String, Object> errors = new LinkedHashMap<>();
        List<MonorepoService> rows = new ArrayList<>();
        Set<String> names = new HashSet<>();
        Set<String> pairs = new HashSet<>();
        for (int i = 0; i < requested.size(); i++) {
            MonorepoServiceDto dto = requested.get(i);
            String prefix = "services[" + i + "].";
            if (dto == null) {
                errors.put("services[" + i + "]", "must not be null");
                continue;
            }
            String repo = strip(dto.repository());
            String folder = stripFolder(dto.folder());
            String name = strip(dto.serviceName());
            String spec = dto.specPath() == null || dto.specPath().isBlank() ? null : strip(dto.specPath());

            repositoryReason(repo).ifPresent(r -> errors.put(prefix + "repository", r));
            relativePathReason(folder).ifPresent(r -> errors.put(prefix + "folder", r));
            nameReason(name).ifPresent(r -> errors.put(prefix + "serviceName", r));
            if (spec != null) {
                relativePathReason(spec).ifPresent(r -> errors.put(prefix + "specPath", r));
            }
            if (!errors.containsKey(prefix + "serviceName")
                    && !names.add(name.toLowerCase(Locale.ROOT))) {
                errors.put(prefix + "serviceName", "is a duplicate");
            }
            if (!errors.containsKey(prefix + "repository") && !errors.containsKey(prefix + "folder")
                    && !pairs.add(repositoryKey(repo) + "#" + folder)) {
                errors.put(prefix + "folder", "is a duplicate for this repository");
            }
            rows.add(new MonorepoService(repo, folder, name, spec));
        }
        if (!errors.isEmpty()) {
            throw new InvalidMonorepoServicesException("Validation failed", errors);
        }
        return List.copyOf(rows);
    }

    private static String strip(String value) {
        return value == null ? "" : value.strip();
    }

    private static String stripFolder(String value) {
        String folder = strip(value);
        while (folder.length() > 1 && folder.endsWith("/")) {
            folder = folder.substring(0, folder.length() - 1);
        }
        return folder;
    }

    private static Optional<String> repositoryReason(String repo) {
        if (repo.isEmpty()) {
            return Optional.of("must not be blank");
        }
        if (repo.length() > MAX_PATH_LENGTH) {
            return Optional.of("must have " + MAX_PATH_LENGTH + " characters or fewer");
        }
        int slash = repo.indexOf('/');
        if (slash <= 0 || slash == repo.length() - 1 || repo.chars().anyMatch(Character::isWhitespace)) {
            return Optional.of("must be like owner/name");
        }
        return Optional.empty();
    }

    private static Optional<String> nameReason(String name) {
        if (name.isEmpty()) {
            return Optional.of("must not be blank");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            return Optional.of("must have " + MAX_NAME_LENGTH + " characters or fewer");
        }
        return Optional.empty();
    }

    private static Optional<String> relativePathReason(String path) {
        if (path.isEmpty()) {
            return Optional.of("must not be blank");
        }
        if (path.length() > MAX_PATH_LENGTH) {
            return Optional.of("must have " + MAX_PATH_LENGTH + " characters or fewer");
        }
        if (path.startsWith("/")) {
            return Optional.of("must be a relative path");
        }
        if (path.contains("..")) {
            return Optional.of("must not contain '..'");
        }
        if (GLOB_CHARACTERS.matcher(path).find()) {
            return Optional.of("must not contain glob characters");
        }
        return Optional.empty();
    }
}
