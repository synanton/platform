package org.synanton.syntology.api.rest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.synanton.syntology.domain.model.project.OntologyPipelineProject;
import org.synanton.syntology.domain.model.project.ProjectArtifact;
import org.synanton.syntology.domain.model.project.ProjectEligibility;
import org.synanton.syntology.domain.model.project.ProjectManifest;
import org.synanton.syntology.domain.model.project.ProjectRelease;
import org.synanton.syntology.domain.model.project.ProjectRevision;
import org.synanton.syntology.domain.model.project.ProjectValidationRun;
import org.synanton.syntology.domain.service.ProjectReleaseService;
import org.synanton.syntology.domain.service.ProjectService;
import org.synanton.syntology.domain.service.ProjectValidationService;

import java.net.URI;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

/** Management API for authoritative project revisions and release-eligibility evidence. */
@RestController
@RequestMapping("/api/v1")
public class ProjectController {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ProjectService projectService;
    private final ProjectValidationService validationService;
    private final ProjectReleaseService releaseService;

    public ProjectController(
            ProjectService projectService,
            ProjectValidationService validationService,
            ProjectReleaseService releaseService
    ) {
        this.projectService = projectService;
        this.validationService = validationService;
        this.releaseService = releaseService;
    }

    @PostMapping("/projects")
    public ResponseEntity<ProjectResponse> createProject(@RequestBody CreateProjectRequest request) {
        OntologyPipelineProject project = projectService.createProject(request.projectId());
        return ResponseEntity.created(URI.create("/api/v1/projects/" + project.projectId()))
                .body(project(project));
    }

    @GetMapping("/projects")
    public List<ProjectResponse> listProjects() {
        return projectService.listProjects().stream().map(ProjectController::project).toList();
    }

    @GetMapping("/projects/{projectId}")
    public ProjectResponse getProject(@PathVariable String projectId) {
        return project(projectService.getProject(projectId));
    }

    @PostMapping("/projects/{projectId}/artifacts")
    public ResponseEntity<ArtifactResponse> createArtifact(
            @PathVariable String projectId,
            @RequestBody CreateArtifactRequest request
    ) {
        if (request.contentBase64() == null || request.contentBase64().isBlank()) {
            throw new IllegalArgumentException("contentBase64 is required");
        }
        ProjectManifest.ArtifactKind kind = ProjectManifest.ArtifactKind.fromWire(request.artifactKind())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unsupported artifact_kind: " + request.artifactKind()));
        ProjectArtifact artifact = projectService.createArtifact(
                projectId, request.artifactId(), kind, request.artifactRevision(), request.mediaType(),
                request.profileId(), request.provenanceRef(), Base64.getDecoder().decode(request.contentBase64()));
        return ResponseEntity.created(URI.create("/api/v1/projects/" + projectId + "/artifacts/"
                + artifact.artifactId() + "/" + artifact.artifactRevision())).body(artifact(artifact));
    }

    @GetMapping("/projects/{projectId}/artifacts/{artifactId}/{artifactRevision}")
    public ArtifactResponse getArtifact(
            @PathVariable String projectId,
            @PathVariable String artifactId,
            @PathVariable long artifactRevision
    ) {
        return artifact(projectService.getArtifact(projectId, artifactId, artifactRevision));
    }

    @PostMapping("/projects/{projectId}/revisions")
    public ResponseEntity<RevisionResponse> createRevision(
            @PathVariable String projectId,
            @RequestBody CreateRevisionRequest request
    ) throws Exception {
        if (request.expectedProjectRevision() == null || request.expectedProjectRevision() < 0) {
            throw new IllegalArgumentException("expectedProjectRevision must be a non-negative integer");
        }
        ProjectRevision revision = projectService.createRevision(
                projectId, request.expectedProjectRevision(), MAPPER.writeValueAsString(request.manifest()));
        return ResponseEntity.created(URI.create("/api/v1/projects/" + projectId + "/revisions/"
                + revision.projectRevision())).body(revision(revision));
    }

    @GetMapping("/projects/{projectId}/revisions")
    public List<RevisionResponse> listRevisions(@PathVariable String projectId) {
        return projectService.listRevisions(projectId).stream().map(ProjectController::revision).toList();
    }

    @GetMapping("/projects/{projectId}/revisions/{projectRevision}")
    public RevisionResponse getRevision(@PathVariable String projectId, @PathVariable long projectRevision) {
        return revision(projectService.getRevision(projectId, projectRevision));
    }

    @PostMapping("/projects/{projectId}/revisions/{projectRevision}/validations")
    public ResponseEntity<ValidationRunResponse> validate(
            @PathVariable String projectId,
            @PathVariable long projectRevision
    ) {
        ProjectValidationRun run = validationService.validate(projectId, projectRevision);
        return ResponseEntity.created(URI.create("/api/v1/projects/" + projectId + "/revisions/"
                + projectRevision + "/validations/" + run.validationRunId())).body(validation(run));
    }

    @GetMapping("/projects/{projectId}/revisions/{projectRevision}/validations")
    public List<ValidationRunResponse> listValidations(
            @PathVariable String projectId,
            @PathVariable long projectRevision
    ) {
        return validationService.listValidationRuns(projectId, projectRevision).stream()
                .map(ProjectController::validation).toList();
    }

    @GetMapping("/projects/{projectId}/revisions/{projectRevision}/validations/{validationRunId}")
    public ValidationRunResponse getValidation(
            @PathVariable String projectId,
            @PathVariable long projectRevision,
            @PathVariable String validationRunId
    ) {
        return validation(validationService.getValidationRun(projectId, projectRevision, validationRunId));
    }

    @GetMapping("/projects/{projectId}/revisions/{projectRevision}/eligibility")
    public EligibilityResponse eligibility(@PathVariable String projectId, @PathVariable long projectRevision) {
        ProjectEligibility eligibility = validationService.evaluateEligibility(projectId, projectRevision);
        return new EligibilityResponse(eligibility.eligible(), eligibility.projectId(), eligibility.projectRevision(),
                eligibility.manifestDigest(), eligibility.inputFingerprint(), eligibility.validationRunId(),
                eligibility.diagnostics());
    }

    @PostMapping("/projects/{projectId}/revisions/{projectRevision}/releases")
    public ResponseEntity<ProjectReleaseResponse> createRelease(
            @PathVariable String projectId,
            @PathVariable long projectRevision,
            @RequestBody CreateProjectReleaseRequest request
    ) {
        ProjectRelease release = releaseService.createRelease(
                projectId, projectRevision, request.expectedManifestDigest());
        return ResponseEntity.created(URI.create("/api/v1/projects/" + projectId + "/releases/"
                + release.releaseId())).body(release(release));
    }

    @GetMapping("/projects/{projectId}/releases")
    public List<ProjectReleaseResponse> listReleases(@PathVariable String projectId) {
        return releaseService.listReleases(projectId).stream().map(ProjectController::release).toList();
    }

    @GetMapping("/projects/{projectId}/releases/{releaseId}")
    public ProjectReleaseResponse getRelease(@PathVariable String projectId, @PathVariable String releaseId) {
        return release(releaseService.getRelease(projectId, releaseId));
    }

    private static ProjectReleaseResponse release(ProjectRelease release) {
        try {
            JsonNode manifest = MAPPER.readTree(release.manifestJson());
            return new ProjectReleaseResponse(release.releaseId(), release.projectId(), release.projectRevision(),
                    release.manifestDigest(), release.validationRunId(), release.createdBy(), release.createdAt(),
                    manifest, manifest.withArray("ontology_modules"), manifest.withArray("validation_refs"));
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Stored project release is not valid JSON", ex);
        }
    }

    private static ProjectResponse project(OntologyPipelineProject project) {
        return new ProjectResponse(project.projectId(), project.ownerActorId(), project.currentRevision(),
                project.createdAt());
    }

    private static ArtifactResponse artifact(ProjectArtifact artifact) {
        return new ArtifactResponse(artifact.artifactId(), artifact.artifactKind().wireValue(),
                artifact.artifactRevision(), artifact.contentDigest(), artifact.mediaType(), artifact.profileId(),
                artifact.provenanceRef(), Base64.getEncoder().encodeToString(artifact.content()), artifact.createdAt());
    }

    private static RevisionResponse revision(ProjectRevision revision) {
        try {
            return new RevisionResponse(revision.projectId(), revision.projectRevision(), revision.manifestDigest(),
                    MAPPER.readTree(revision.manifestJson()), revision.createdBy(), revision.createdAt());
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Stored revision is not valid JSON", ex);
        }
    }

    private static ValidationRunResponse validation(ProjectValidationRun run) {
        try {
            return new ValidationRunResponse(run.validationRunId(), run.projectId(), run.projectRevision(),
                    run.manifestDigest(), run.validatorVersion(), run.profileVersion(), run.rulesetVersion(),
                    run.inputFingerprint(), run.outcome(), run.resultDigest(), MAPPER.readTree(run.diagnosticsJson()),
                    run.createdBy(), run.createdAt());
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Stored validation result is not valid JSON", ex);
        }
    }

    public record CreateProjectRequest(String projectId) {
    }

    public record CreateArtifactRequest(
            String artifactId,
            String artifactKind,
            long artifactRevision,
            String mediaType,
            String profileId,
            String provenanceRef,
            String contentBase64
    ) {
    }

    public record CreateRevisionRequest(Long expectedProjectRevision, JsonNode manifest) {
    }

    public record CreateProjectReleaseRequest(String expectedManifestDigest) {
    }

    public record ProjectReleaseResponse(
            String releaseId,
            String projectId,
            long projectRevision,
            String manifestDigest,
            String validationRunId,
            String createdBy,
            Instant createdAt,
            JsonNode manifest,
            JsonNode ontologyModules,
            JsonNode validationRefs
    ) {
    }

    public record ProjectResponse(String projectId, String ownerActorId, long currentRevision, Instant createdAt) {
    }

    public record ArtifactResponse(
            String artifactId,
            String artifactKind,
            long artifactRevision,
            String contentDigest,
            String mediaType,
            String profileId,
            String provenanceRef,
            String contentBase64,
            Instant createdAt
    ) {
    }

    public record RevisionResponse(
            String projectId,
            long projectRevision,
            String manifestDigest,
            JsonNode manifest,
            String createdBy,
            Instant createdAt
    ) {
    }

    public record ValidationRunResponse(
            String validationRunId,
            String projectId,
            long projectRevision,
            String manifestDigest,
            String validatorVersion,
            String profileVersion,
            String rulesetVersion,
            String inputFingerprint,
            String outcome,
            String resultDigest,
            JsonNode validationResult,
            String createdBy,
            Instant createdAt
    ) {
    }

    public record EligibilityResponse(
            boolean eligible,
            String projectId,
            long projectRevision,
            String manifestDigest,
            String inputFingerprint,
            String validationRunId,
            List<org.synanton.syntology.domain.model.project.ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
    }
}
