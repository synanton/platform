package org.synanton.syntology.domain.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.synanton.syntology.domain.model.project.OntologyPipelineProject;
import org.synanton.syntology.domain.model.project.ProjectEligibility;
import org.synanton.syntology.domain.model.project.ProjectManifestValidationResult;
import org.synanton.syntology.domain.model.project.ProjectRelease;
import org.synanton.syntology.domain.model.project.ProjectReleaseModule;
import org.synanton.syntology.domain.model.project.ProjectRevision;
import org.synanton.syntology.domain.port.out.ProjectRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Eligible-snapshot ProjectRelease creation and immutable inspection. */
@Service
public class ProjectReleaseService {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ProjectRepository projectRepository;
    private final ProjectAuthorizationService authorizationService;
    private final ProjectValidationService validationService;
    private final ProjectManifestDigest manifestDigest;
    private final Clock clock;

    public ProjectReleaseService(
            ProjectRepository projectRepository,
            ProjectAuthorizationService authorizationService,
            ProjectValidationService validationService,
            ProjectManifestDigest manifestDigest,
            Clock clock
    ) {
        this.projectRepository = projectRepository;
        this.authorizationService = authorizationService;
        this.validationService = validationService;
        this.manifestDigest = manifestDigest;
        this.clock = clock;
    }

    @Transactional
    public ProjectRelease createRelease(String projectId, long projectRevision, String expectedManifestDigest) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        if (expectedManifestDigest == null || expectedManifestDigest.isBlank()) {
            throw new IllegalArgumentException("expectedManifestDigest is required");
        }
        OntologyPipelineProject project = projectRepository.findProjectForUpdate(actor.tenantId(), projectId)
                .orElseThrow(() -> new ProjectNotFoundException("Project not found: " + projectId));
        if (!project.ownerActorId().equals(actor.actorId())) {
            throw new ProjectNotFoundException("Project not found: " + projectId);
        }
        ProjectRevision revision = projectRepository.findRevision(actor.tenantId(), projectId, projectRevision)
                .orElseThrow(() -> new ProjectNotFoundException("Project revision not found: " + projectRevision));
        if (!revision.manifestDigest().equals(expectedManifestDigest)) {
            throw new ProjectConflictException("Expected manifest digest does not match the immutable revision");
        }
        verifyStoredManifestDigest(revision);
        Optional<ProjectRelease> existing = projectRepository.findProjectReleaseByRevision(
                actor.tenantId(), projectId, projectRevision);
        if (existing.isPresent()) {
            return existing.get();
        }
        if (project.currentRevision() != projectRevision) {
            throw new ProjectConflictException("Project revision is no longer the current draft snapshot");
        }
        ProjectEligibility eligibility = validationService.evaluateEligibility(projectId, projectRevision);
        if (!eligibility.eligible() || eligibility.validationRunId() == null) {
            throw new ProjectValidationException(
                    "Project revision is not eligible for release", eligibility.diagnostics());
        }
        String releaseId = ProjectIdentity.projectReleaseId(
                actor.tenantId(), projectId, projectRevision, revision.manifestDigest()).toString();
        ProjectRelease candidate = new ProjectRelease(
                actor.tenantId(), releaseId, projectId, projectRevision, revision.manifestDigest(),
                revision.manifestJson(), eligibility.validationRunId(), actor.actorId(), Instant.now(clock));
        projectRepository.insertProjectRelease(candidate);
        ProjectRelease persisted = projectRepository.findProjectReleaseById(actor.tenantId(), releaseId)
                .orElseThrow(() -> new IllegalStateException(
                        "Persisted ProjectRelease could not be read: " + releaseId));
        if (!persisted.projectId().equals(projectId)
                || persisted.projectRevision() != projectRevision
                || !persisted.manifestDigest().equals(revision.manifestDigest())) {
            throw new ProjectConflictException("Project revision already has a conflicting release");
        }
        return persisted;
    }

    public ProjectRelease getRelease(String projectId, String releaseId) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        authorizationService.requireOwnedProject(actor, projectId);
        return projectRepository.findProjectRelease(actor.tenantId(), projectId, releaseId)
                .orElseThrow(() -> new ProjectNotFoundException("Project release not found: " + releaseId));
    }

    public List<ProjectRelease> listReleases(String projectId) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        authorizationService.requireOwnedProject(actor, projectId);
        return projectRepository.listProjectReleases(actor.tenantId(), projectId);
    }

    public ProjectReleaseModule resolveModule(
            String tenantId, String actorId, String releaseId, String ontologyId) {
        if (tenantId == null || tenantId.isBlank()
                || actorId == null || actorId.isBlank()) {
            throw new ProjectAuthenticationException("Verified tenant and actor context are required");
        }
        ProjectRelease release = projectRepository.findProjectReleaseById(tenantId, releaseId)
                .orElseThrow(() -> new ProjectNotFoundException("Project release not found: " + releaseId));
        if (!"synflux-extraction".equals(actorId) && !release.createdBy().equals(actorId)) {
            throw new ProjectNotFoundException("Project release not found: " + releaseId);
        }
        try {
            JsonNode modules = MAPPER.readTree(release.manifestJson()).withArray("ontology_modules");
            for (JsonNode module : modules) {
                if (ontologyId.equals(module.get("ontology_definition_id").asText())) {
                    return new ProjectReleaseModule(
                            release.releaseId(), release.manifestDigest(), ontologyId,
                            module.get("ontology_release_id").asText(),
                            module.get("ontology_release_digest").asText());
                }
            }
            throw new ProjectReleaseModuleNotFoundException(
                    "Ontology module is not contained in project release");
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Stored project release manifest is not valid JSON", ex);
        }
    }

    private void verifyStoredManifestDigest(ProjectRevision revision) {
        try {
            String computed = manifestDigest.calculate(MAPPER.readTree(revision.manifestJson()));
            if (!computed.equals(revision.manifestDigest())) {
                throw new ProjectValidationException("Stored manifest does not match its immutable digest",
                        List.of(ProjectManifestValidationResult.Diagnostic.error(
                                "manifest_digest_mismatch", "/manifest_digest", null,
                                "Persisted manifest content does not match the revision manifest digest.",
                                "Restore the exact immutable revision snapshot before publication.")));
            }
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Stored project revision is not valid JSON", ex);
        }
    }
}
