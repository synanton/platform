package org.synanton.syntology.domain.service;

import org.springframework.stereotype.Service;
import org.synanton.common.tenant.TenantContext;
import org.synanton.syntology.domain.model.project.OntologyPipelineProject;
import org.synanton.syntology.domain.port.out.ProjectRepository;

/** Verified-context and project-owner authorization enforced at the domain service boundary. */
@Service
public class ProjectAuthorizationService {
    private final ProjectRepository projectRepository;

    public ProjectAuthorizationService(ProjectRepository projectRepository) {
        this.projectRepository = projectRepository;
    }

    public Actor requireActor() {
        TenantContext context = TenantContext.get();
        if (context == null || !TenantContext.isAuthenticated()
                || context.subject() == null || context.subject().isBlank()) {
            throw new ProjectAuthenticationException("Authenticated actor context is required");
        }
        String tenantId = context.requireTenantId();
        return new Actor(tenantId, context.subject());
    }

    public OntologyPipelineProject requireOwnedProject(Actor actor, String projectId) {
        OntologyPipelineProject project = projectRepository.findProject(actor.tenantId(), projectId)
                .orElseThrow(() -> new ProjectNotFoundException("Project not found: " + projectId));
        if (!project.ownerActorId().equals(actor.actorId())) {
            throw new ProjectNotFoundException("Project not found: " + projectId);
        }
        return project;
    }

    public record Actor(String tenantId, String actorId) {
    }
}
