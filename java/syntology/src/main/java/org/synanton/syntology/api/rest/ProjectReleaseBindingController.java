package org.synanton.syntology.api.rest;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.synanton.common.tenant.TenantContext;
import org.synanton.syntology.domain.model.project.ProjectReleaseModule;
import org.synanton.syntology.domain.service.ProjectNotFoundException;
import org.synanton.syntology.domain.service.ProjectReleaseModuleNotFoundException;
import org.synanton.syntology.domain.service.ProjectReleaseService;

import java.util.Map;

/** Internal exact ProjectRelease ontology-module resolution for processing-run binding. */
@RestController
@RequestMapping("/v1/tenants")
public class ProjectReleaseBindingController {
    private final ProjectReleaseService releaseService;

    public ProjectReleaseBindingController(ProjectReleaseService releaseService) {
        this.releaseService = releaseService;
    }

    @GetMapping("/{tenantId}/project-releases/{releaseId}/ontology-modules/{ontologyId}")
    public ResponseEntity<?> resolveModule(
            @PathVariable String tenantId,
            @PathVariable String releaseId,
            @PathVariable String ontologyId
    ) {
        TenantContext context = TenantContext.get();
        if (context == null || context.tenantId() == null || context.tenantId().isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "unauthorized"));
        }
        if (!tenantId.equals(context.tenantId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "tenant_scope_mismatch"));
        }
        if (context.subject() == null || context.subject().isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "unauthorized"));
        }
        try {
            ProjectReleaseModule module = releaseService.resolveModule(
                    tenantId, context.subject(), releaseId, ontologyId);
            String ontologyDigest = module.ontologyReleaseDigest().startsWith("sha256:")
                    ? module.ontologyReleaseDigest().substring("sha256:".length())
                    : module.ontologyReleaseDigest();
            return ResponseEntity.ok(new ProjectReleaseModuleResponse(
                    module.projectReleaseId(), module.projectReleaseDigest(), module.ontologyId(),
                    module.ontologyReleaseId(), ontologyDigest));
        } catch (ProjectReleaseModuleNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("error", "ontology_module_not_found",
                            "ontologyId", ontologyId));
        } catch (ProjectNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("error", "project_release_not_found",
                            "releaseId", releaseId));
        }
    }

    public record ProjectReleaseModuleResponse(
            String projectReleaseId,
            String projectReleaseDigest,
            String ontologyId,
            String releaseId,
            String releaseDigest
    ) {
    }
}
