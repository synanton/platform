package org.synanton.syntology.domain.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.synanton.syntology.domain.model.project.OntologyPipelineProject;
import org.synanton.syntology.domain.model.project.ProjectArtifact;
import org.synanton.syntology.domain.model.project.ProjectManifest;
import org.synanton.syntology.domain.model.project.ProjectManifestValidationResult;
import org.synanton.syntology.domain.model.project.ProjectRevision;
import org.synanton.syntology.domain.port.out.ProjectRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/** Authoritative project, immutable artifact, and optimistic-revision operations. */
@Service
public class ProjectService {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern SAFE_IDENTIFIER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");

    private final ProjectRepository projectRepository;
    private final ProjectAuthorizationService authorizationService;
    private final ProjectManifestValidator manifestValidator;
    private final ProjectManifestDigest manifestDigest;
    private final ProjectArtifactVerifier artifactVerifier;
    private final Clock clock;

    public ProjectService(
            ProjectRepository projectRepository,
            ProjectAuthorizationService authorizationService,
            ProjectManifestValidator manifestValidator,
            ProjectManifestDigest manifestDigest,
            ProjectArtifactVerifier artifactVerifier,
            Clock clock
    ) {
        this.projectRepository = projectRepository;
        this.authorizationService = authorizationService;
        this.manifestValidator = manifestValidator;
        this.manifestDigest = manifestDigest;
        this.artifactVerifier = artifactVerifier;
        this.clock = clock;
    }

    public OntologyPipelineProject createProject(String projectId) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        requireIdentifier(projectId, "project_id");
        Optional<OntologyPipelineProject> existing = projectRepository.findProject(actor.tenantId(), projectId);
        if (existing.isPresent()) {
            if (!existing.get().ownerActorId().equals(actor.actorId())) {
                throw new ProjectNotFoundException("Project not found: " + projectId);
            }
            return existing.get();
        }
        OntologyPipelineProject project = new OntologyPipelineProject(
                actor.tenantId(), projectId, actor.actorId(), 0, Instant.now(clock));
        try {
            projectRepository.insertProject(project);
            return project;
        } catch (DuplicateKeyException ex) {
            OntologyPipelineProject stored = projectRepository.findProject(actor.tenantId(), projectId)
                    .orElseThrow(() -> new ProjectConflictException("Project already exists: " + projectId));
            if (!stored.ownerActorId().equals(actor.actorId())) {
                throw new ProjectNotFoundException("Project not found: " + projectId);
            }
            return stored;
        }
    }

    public OntologyPipelineProject getProject(String projectId) {
        return authorizationService.requireOwnedProject(authorizationService.requireActor(), projectId);
    }

    public List<OntologyPipelineProject> listProjects() {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        return projectRepository.listProjects(actor.tenantId(), actor.actorId());
    }

    public ProjectArtifact createArtifact(
            String projectId,
            String artifactId,
            ProjectManifest.ArtifactKind artifactKind,
            long artifactRevision,
            String mediaType,
            String profileId,
            String provenanceRef,
            byte[] content
    ) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        authorizationService.requireOwnedProject(actor, projectId);
        requireIdentifier(artifactId, "artifact_id");
        requireText(mediaType, "media_type");
        requireText(provenanceRef, "provenance_ref");
        if (artifactKind == null || artifactRevision <= 0 || content == null) {
            throw new IllegalArgumentException("artifact_kind, positive artifact_revision, and content are required");
        }
        ProjectArtifact candidate = new ProjectArtifact(
                actor.tenantId(), projectId, artifactId, artifactKind, artifactRevision,
                "sha256:" + OntologyDigest.sha256(content), mediaType, profileId, provenanceRef, content,
                Instant.now(clock));
        Optional<ProjectArtifact> existing = projectRepository.findArtifact(
                actor.tenantId(), projectId, artifactId, artifactRevision);
        if (existing.isPresent()) {
            ProjectArtifact stored = existing.get();
            if (!sameArtifact(stored, candidate)) {
                throw new ProjectConflictException("Immutable artifact revision already exists with different content");
            }
            return stored;
        }
        try {
            projectRepository.insertArtifact(candidate);
            return candidate;
        } catch (DuplicateKeyException ex) {
            ProjectArtifact stored = projectRepository.findArtifact(
                            actor.tenantId(), projectId, artifactId, artifactRevision)
                    .orElseThrow(() -> new ProjectConflictException("Immutable artifact revision already exists"));
            if (!sameArtifact(stored, candidate)) {
                throw new ProjectConflictException("Immutable artifact revision already exists with different content");
            }
            return stored;
        }
    }

    public ProjectArtifact getArtifact(String projectId, String artifactId, long artifactRevision) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        authorizationService.requireOwnedProject(actor, projectId);
        return projectRepository.findArtifact(actor.tenantId(), projectId, artifactId, artifactRevision)
                .orElseThrow(() -> new ProjectNotFoundException("Artifact revision not found"));
    }

    @Transactional
    public ProjectRevision createRevision(String projectId, long expectedRevision, String manifestJson) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        OntologyPipelineProject project = projectRepository.findProjectForUpdate(actor.tenantId(), projectId)
                .orElseThrow(() -> new ProjectNotFoundException("Project not found: " + projectId));
        requireOwner(project, actor);
        if (project.currentRevision() != expectedRevision) {
            throw new ProjectConflictException("Project head changed; expected current revision is "
                    + project.currentRevision());
        }
        ProjectManifestValidationResult result = manifestValidator.validate(
                actor.tenantId(), actor.actorId(), manifestJson);
        if (!result.valid()) {
            throw new ProjectValidationException("Project manifest validation failed", result.diagnostics());
        }
        try {
            JsonNode manifest = MAPPER.readTree(manifestJson);
            long nextRevision = expectedRevision + 1;
            if (!projectId.equals(manifest.get("project_id").asText())
                    || manifest.get("project_revision").asLong() != nextRevision) {
                throw new ProjectConflictException(
                        "Manifest project/revision does not match the expected next revision");
            }
            ProjectRevision revision = new ProjectRevision(
                    actor.tenantId(), projectId, nextRevision, result.computedDigest(),
                    manifestDigest.canonicalizeDocument(manifest), actor.actorId(), Instant.now(clock));
            artifactVerifier.verifyAndFingerprint(revision);
            verifyValidationRefs(revision, manifest.withArray("validation_refs"));
            if (!projectRepository.advanceHead(
                    actor.tenantId(), projectId, actor.actorId(), expectedRevision, nextRevision)) {
                throw new ProjectConflictException("Project head changed concurrently");
            }
            projectRepository.insertRevision(revision);
            return revision;
        } catch (DuplicateKeyException ex) {
            throw new ProjectConflictException("Project revision already exists with different content");
        } catch (java.io.IOException ex) {
            throw new IllegalArgumentException("Manifest is not valid JSON", ex);
        }
    }

    public ProjectRevision getRevision(String projectId, long projectRevision) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        authorizationService.requireOwnedProject(actor, projectId);
        return projectRepository.findRevision(actor.tenantId(), projectId, projectRevision)
                .orElseThrow(() -> new ProjectNotFoundException("Project revision not found: " + projectRevision));
    }

    public List<ProjectRevision> listRevisions(String projectId) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        authorizationService.requireOwnedProject(actor, projectId);
        return projectRepository.listRevisions(actor.tenantId(), projectId);
    }

    private void verifyValidationRefs(ProjectRevision revision, JsonNode validationRefs) {
        List<ProjectManifestValidationResult.Diagnostic> diagnostics = new ArrayList<>();
        int index = 0;
        for (JsonNode reference : validationRefs) {
            String path = "/validation_refs/" + index++;
            String runId = reference.get("validation_run_id").asText();
            projectRepository.findValidationRunById(revision.tenantId(), runId)
                    .ifPresentOrElse(run -> {
                        if (!run.projectId().equals(revision.projectId())
                                || !run.validatorVersion().equals(reference.get("validator_version").asText())
                                || !run.profileVersion().equals(reference.get("profile_version").asText())
                                || !run.resultDigest().equals(reference.get("result_digest").asText())) {
                            diagnostics.add(ProjectManifestValidationResult.Diagnostic.error(
                                    "validation_reference_mismatch", path, runId,
                                    "Validation reference does not match the immutable validation run.",
                                    "Pin the exact validation run versions and result digest."));
                        }
                    }, () -> diagnostics.add(ProjectManifestValidationResult.Diagnostic.error(
                            "validation_reference_unavailable", path, runId,
                            "Referenced validation run is unavailable: " + runId + ".",
                            "Register immutable validation evidence before referencing it.")));
        }
        if (!diagnostics.isEmpty()) {
            throw new ProjectValidationException("Validation references are not authoritative", diagnostics);
        }
    }

    private boolean sameArtifact(ProjectArtifact stored, ProjectArtifact candidate) {
        return stored.projectId().equals(candidate.projectId())
                && stored.artifactId().equals(candidate.artifactId())
                && stored.artifactKind() == candidate.artifactKind()
                && stored.artifactRevision() == candidate.artifactRevision()
                && stored.contentDigest().equals(candidate.contentDigest())
                && stored.mediaType().equals(candidate.mediaType())
                && java.util.Objects.equals(stored.profileId(), candidate.profileId())
                && stored.provenanceRef().equals(candidate.provenanceRef())
                && Arrays.equals(stored.content(), candidate.content());
    }

    private void requireOwner(OntologyPipelineProject project, ProjectAuthorizationService.Actor actor) {
        if (!project.ownerActorId().equals(actor.actorId())) {
            throw new ProjectNotFoundException("Project not found: " + project.projectId());
        }
    }

    private void requireIdentifier(String value, String field) {
        requireText(value, field);
        if (!SAFE_IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException(field + " must be a URI-safe identifier of at most 128 characters");
        }
    }

    private void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
    }
}
