package org.synanton.syntology.domain.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.synanton.syntology.domain.model.project.ProjectEligibility;
import org.synanton.syntology.domain.model.project.ProjectManifestValidationResult;
import org.synanton.syntology.domain.model.project.ProjectRevision;
import org.synanton.syntology.domain.model.project.ProjectValidationRun;
import org.synanton.syntology.domain.port.out.ProjectRepository;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Immutable revision-and-digest-bound validation evidence and deterministic eligibility evaluation. */
@Service
public class ProjectValidationService {
    static final String VALIDATOR_VERSION = "syntology-project-manifest-validator-v1";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ProjectRepository projectRepository;
    private final ProjectAuthorizationService authorizationService;
    private final ProjectManifestValidator manifestValidator;
    private final ProjectManifestDigest manifestDigest;
    private final ProjectArtifactVerifier artifactVerifier;
    private final Clock clock;

    public ProjectValidationService(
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

    @Transactional
    public ProjectValidationRun validate(String projectId, long projectRevision) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        authorizationService.requireOwnedProject(actor, projectId);
        ProjectRevision revision = revision(actor, projectId, projectRevision);
        String inputFingerprint = artifactVerifier.verifyAndFingerprint(revision);
        ProjectManifestValidationResult result = manifestValidator.validate(
                actor.tenantId(), actor.actorId(), revision.manifestJson());
        String profileVersion = profileVersion(revision);
        String resultDigest = resultDigest(result);
        String validationRunId = "validation:" + ProjectIdentity.validationRunId(
                actor.tenantId(), projectId, projectRevision, revision.manifestDigest(),
                VALIDATOR_VERSION, ProjectArtifactVerifier.RULESET_VERSION, inputFingerprint, resultDigest);
        ProjectValidationRun candidate = new ProjectValidationRun(
                actor.tenantId(), projectId, projectRevision, revision.manifestDigest(), validationRunId,
                VALIDATOR_VERSION, profileVersion, ProjectArtifactVerifier.RULESET_VERSION, inputFingerprint,
                result.valid() ? ProjectValidationRun.SUCCESS : ProjectValidationRun.FAILED,
                resultDigest, diagnosticsJson(result), actor.actorId(), Instant.now(clock));
        Optional<ProjectValidationRun> existing = projectRepository.findValidationRunById(
                actor.tenantId(), validationRunId);
        if (existing.isPresent()) {
            if (!sameValidation(existing.get(), candidate)) {
                throw new ProjectConflictException("Validation run identity exists with different evidence");
            }
            return existing.get();
        }
        try {
            projectRepository.insertValidationRun(candidate);
            return projectRepository.findValidationRunById(actor.tenantId(), validationRunId)
                    .orElseThrow(() -> new IllegalStateException(
                            "Persisted validation run could not be read: " + validationRunId));
        } catch (DuplicateKeyException ex) {
            ProjectValidationRun stored = projectRepository.findValidationRunById(actor.tenantId(), validationRunId)
                    .orElseThrow(() -> new ProjectConflictException("Validation run identity collision"));
            if (!sameValidation(stored, candidate)) {
                throw new ProjectConflictException("Validation run identity exists with different evidence");
            }
            return stored;
        }
    }

    public ProjectValidationRun getValidationRun(String projectId, long projectRevision, String validationRunId) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        authorizationService.requireOwnedProject(actor, projectId);
        ProjectValidationRun run = projectRepository.findValidationRunById(actor.tenantId(), validationRunId)
                .orElseThrow(() -> new ProjectNotFoundException("Validation run not found"));
        if (run.projectRevision() != projectRevision || !run.projectId().equals(projectId)) {
            throw new ProjectNotFoundException("Validation run not found for project revision");
        }
        return run;
    }

    public List<ProjectValidationRun> listValidationRuns(String projectId, long projectRevision) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        authorizationService.requireOwnedProject(actor, projectId);
        revision(actor, projectId, projectRevision);
        return projectRepository.listValidationRuns(actor.tenantId(), projectId, projectRevision);
    }

    public ProjectEligibility evaluateEligibility(String projectId, long projectRevision) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        authorizationService.requireOwnedProject(actor, projectId);
        ProjectRevision revision = revision(actor, projectId, projectRevision);
        String inputFingerprint = artifactVerifier.verifyAndFingerprint(revision);
        ProjectManifestValidationResult currentResult = manifestValidator.validate(
                actor.tenantId(), actor.actorId(), revision.manifestJson());
        String currentResultDigest = resultDigest(currentResult);
        String validationRunId = "validation:" + ProjectIdentity.validationRunId(
                actor.tenantId(), projectId, projectRevision, revision.manifestDigest(),
                VALIDATOR_VERSION, ProjectArtifactVerifier.RULESET_VERSION, inputFingerprint, currentResultDigest);
        Optional<ProjectValidationRun> exactRun = projectRepository.findValidationRunById(
                actor.tenantId(), validationRunId);
        Optional<ProjectValidationRun> evidence = exactRun
                .filter(run -> run.outcome().equals(ProjectValidationRun.SUCCESS)
                        && run.manifestDigest().equals(revision.manifestDigest())
                        && run.profileVersion().equals(profileVersion(revision))
                        && run.resultDigest().equals(currentResultDigest));
        if (currentResult.valid() && evidence.isPresent()) {
            return new ProjectEligibility(true, projectId, projectRevision, revision.manifestDigest(),
                    inputFingerprint, validationRunId, List.of());
        }
        if (!currentResult.valid()) {
            return new ProjectEligibility(false, projectId, projectRevision, revision.manifestDigest(),
                    inputFingerprint, exactRun.map(ProjectValidationRun::validationRunId).orElse(null),
                    currentResult.diagnostics());
        }
        if (exactRun.isPresent() && exactRun.get().outcome().equals(ProjectValidationRun.FAILED)) {
            return new ProjectEligibility(false, projectId, projectRevision, revision.manifestDigest(),
                    inputFingerprint, validationRunId,
                    List.of(ProjectManifestValidationResult.Diagnostic.error("validation_failed", "", null,
                            "The required validation run failed for this exact revision and input fingerprint.",
                            "Resolve the recorded diagnostics and rerun validation.")));
        }
        List<ProjectValidationRun> runs = projectRepository.listValidationRuns(
                actor.tenantId(), projectId, projectRevision);
        String code = runs.isEmpty() ? "validation_required" : "validation_stale";
        String message = runs.isEmpty()
                ? "No required validation run succeeded against this exact revision and input fingerprint."
                : "Existing validation evidence does not match the current artifact/dependency/ruleset fingerprint.";
        return new ProjectEligibility(false, projectId, projectRevision, revision.manifestDigest(), inputFingerprint,
                null, List.of(ProjectManifestValidationResult.Diagnostic.error(code, "", null, message,
                        "Run validation against the exact revision and current immutable inputs.")));
    }

    private ProjectRevision revision(ProjectAuthorizationService.Actor actor, String projectId, long projectRevision) {
        return projectRepository.findRevision(actor.tenantId(), projectId, projectRevision)
                .orElseThrow(() -> new ProjectNotFoundException("Project revision not found: " + projectRevision));
    }

    private String profileVersion(ProjectRevision revision) {
        try {
            return MAPPER.readTree(revision.manifestJson()).get("project_profile").asText();
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Stored project revision is not valid JSON", ex);
        }
    }

    private String resultDigest(ProjectManifestValidationResult result) {
        return "sha256:" + OntologyDigest.sha256(manifestDigest.canonicalize(MAPPER.valueToTree(result))
                .getBytes(StandardCharsets.UTF_8));
    }

    private String diagnosticsJson(ProjectManifestValidationResult result) {
        try {
            return MAPPER.writeValueAsString(result);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("Could not serialize validation diagnostics", ex);
        }
    }

    private boolean sameValidation(ProjectValidationRun stored, ProjectValidationRun candidate) {
        return stored.projectId().equals(candidate.projectId())
                && stored.projectRevision() == candidate.projectRevision()
                && stored.manifestDigest().equals(candidate.manifestDigest())
                && stored.validatorVersion().equals(candidate.validatorVersion())
                && stored.profileVersion().equals(candidate.profileVersion())
                && stored.rulesetVersion().equals(candidate.rulesetVersion())
                && stored.inputFingerprint().equals(candidate.inputFingerprint())
                && stored.outcome().equals(candidate.outcome())
                && stored.resultDigest().equals(candidate.resultDigest())
                && stored.diagnosticsJson().equals(candidate.diagnosticsJson());
    }
}
