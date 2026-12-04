package io.cartogra.ingestion.domain;

import org.jspecify.annotations.Nullable;

import java.util.List;

/** One folder of a repository that an admin names as a service. The repository is as the SCM gives it. */
public record MonorepoService(String repository, String folder, String serviceName, @Nullable String specPath) {

    public String externalId() {
        return repository + "#" + folder;
    }

    /** The files to probe for the spec: the spec file of the row, else the probe order inside the folder. */
    public List<String> specProbeOrder(List<String> tenantProbeOrder) {
        if (specPath != null) {
            return List.of(specPath);
        }
        return tenantProbeOrder.stream().map(path -> folder + "/" + path).toList();
    }
}
