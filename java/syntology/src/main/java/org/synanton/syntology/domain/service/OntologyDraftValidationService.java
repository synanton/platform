package org.synanton.syntology.domain.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.synanton.syntology.domain.model.ontology.OntologyDraft;
import org.synanton.syntology.domain.model.ontology.OntologyDraftSnapshot;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationOutcome;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationRun;
import org.synanton.syntology.domain.port.out.OntologyDraftRepository;
import org.synanton.syntology.domain.port.out.OntologyDraftValidationRepository;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

/** Submit, persist, inspect and complete exact-snapshot ontology draft validation runs. */
@Service
public class OntologyDraftValidationService {
    public static final String VALIDATOR_VERSION = "syntology-ontology-draft-validator-v1";
    public static final String RULESET_VERSION = "ontology-draft-rules-v1";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final OntologyDraftRepository draftRepository;
    private final OntologyDraftValidationRepository validationRepository;
    private final ProjectAuthorizationService authorizationService;
    private final ProjectManifestDigest manifestDigest;
    private final Clock clock;

    public OntologyDraftValidationService(
            OntologyDraftRepository draftRepository,
            OntologyDraftValidationRepository validationRepository,
            ProjectAuthorizationService authorizationService,
            ProjectManifestDigest manifestDigest,
            Clock clock
    ) {
        this.draftRepository = draftRepository;
        this.validationRepository = validationRepository;
        this.authorizationService = authorizationService;
        this.manifestDigest = manifestDigest;
        this.clock = clock;
    }

    @Transactional
    public OntologyDraftValidationRun submit(String ontologyId, long draftRevision) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        if (!OntologyDraftValidator.isValidOntologyId(ontologyId)) {
            throw new IllegalArgumentException(
                    "ontologyId must be a URI-safe identifier of at most 64 characters");
        }
        if (draftRevision < 1) {
            throw new IllegalArgumentException("draftRevision must be at least 1");
        }
        OntologyDraft draft = draftRepository.findDraftForUpdate(actor.tenantId(), ontologyId)
                .filter(found -> found.ownerActorId().equals(actor.actorId()))
                .orElseThrow(() -> new OntologyDraftNotFoundException(ontologyId));
        if (draft.revision() != draftRevision) {
            throw new OntologyAuthoringConflictException(
                    "Draft revision " + draftRevision + " is not current; current revision is "
                            + draft.revision());
        }
        OntologyDraftSnapshot snapshot = new OntologyDraftSnapshot(
                draft.ontologyId(), draft.revision(), draft.name(), draft.description(),
                draft.namespaces(), draft.classes(), draft.properties());
        String contentDigest = contentDigest(snapshot);
        String validationRunId = "validation:" + ProjectIdentity.ontologyDraftValidationRunId(
                actor.tenantId(), ontologyId, draftRevision, contentDigest,
                VALIDATOR_VERSION, RULESET_VERSION);
        var existing = validationRepository.findById(actor.tenantId(), validationRunId);
        if (existing.isPresent()) {
            return verifiedExisting(
                    actor, ontologyId, draftRevision, contentDigest, validationRunId, existing.get());
        }
        Instant now = clock.instant();
        OntologyDraftValidationRun candidate = new OntologyDraftValidationRun(
                actor.tenantId(), validationRunId, ontologyId, draftRevision, actor.actorId(),
                contentDigest, snapshot, VALIDATOR_VERSION, RULESET_VERSION,
                OntologyDraftValidationOutcome.QUEUED, null, List.of(),
                actor.actorId(), now, null, null, 0);
        if (!validationRepository.insert(candidate)) {
            OntologyDraftValidationRun concurrent = validationRepository.findById(
                            actor.tenantId(), validationRunId)
                    .orElseThrow(() -> new OntologyAuthoringConflictException(
                            "Validation run identity collision"));
            return verifiedExisting(
                    actor, ontologyId, draftRevision, contentDigest, validationRunId, concurrent);
        }
        return validationRepository.findById(actor.tenantId(), validationRunId)
                .orElseThrow(() -> new DataAccessResourceFailureException(
                        "Persisted validation run could not be read"));
    }

    public OntologyDraftValidationRun getRun(String ontologyId, String validationRunId) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        return ownedRun(actor, ontologyId, validationRunId);
    }

    public List<OntologyDraftValidationRun> listRuns(String ontologyId) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        return validationRepository.listByOntology(actor.tenantId(), ontologyId).stream()
                .filter(run -> run.draftOwnerActorId().equals(actor.actorId()))
                .toList();
    }

    public String contentDigest(OntologyDraftSnapshot snapshot) {
        try {
            String canonical = manifestDigest.canonicalizeDocument(MAPPER.valueToTree(snapshot));
            return "sha256:" + OntologyDigest.sha256(canonical.getBytes(StandardCharsets.UTF_8));
        } catch (IllegalArgumentException failure) {
            throw new IllegalStateException("Could not canonicalize ontology draft snapshot", failure);
        }
    }

    public String resultDigest(OntologyDraftValidationRun run,
                               OntologyDraftValidationOutcome outcome,
                               List<org.synanton.syntology.domain.model.ontology.OntologyDraftDiagnostic> diagnostics) {
        try {
            java.util.Map<String, Object> evidence = new java.util.LinkedHashMap<>();
            evidence.put("ontology_id", run.ontologyId());
            evidence.put("draft_revision", run.draftRevision());
            evidence.put("content_digest", run.contentDigest());
            evidence.put("validator_version", run.validatorVersion());
            evidence.put("ruleset_version", run.rulesetVersion());
            evidence.put("outcome", outcome.name());
            evidence.put("diagnostics", diagnostics);
            String canonical = manifestDigest.canonicalizeDocument(MAPPER.valueToTree(evidence));
            return "sha256:" + OntologyDigest.sha256(canonical.getBytes(StandardCharsets.UTF_8));
        } catch (IllegalArgumentException failure) {
            throw new IllegalStateException("Could not canonicalize validation result", failure);
        }
    }

    private OntologyDraftValidationRun verifiedExisting(
            ProjectAuthorizationService.Actor actor,
            String ontologyId,
            long draftRevision,
            String contentDigest,
            String validationRunId,
            OntologyDraftValidationRun existing
    ) {
        if (!existing.draftOwnerActorId().equals(actor.actorId())) {
            throw new OntologyDraftNotFoundException(ontologyId);
        }
        if (!existing.ontologyId().equals(ontologyId)
                || existing.draftRevision() != draftRevision
                || !existing.contentDigest().equals(contentDigest)
                || !existing.validatorVersion().equals(VALIDATOR_VERSION)
                || !existing.rulesetVersion().equals(RULESET_VERSION)) {
            throw new OntologyAuthoringConflictException(
                    "Validation run identity exists with different snapshot evidence: "
                            + validationRunId);
        }
        return existing;
    }

    private OntologyDraftValidationRun ownedRun(
            ProjectAuthorizationService.Actor actor, String ontologyId, String validationRunId) {
        return validationRepository.findById(actor.tenantId(), validationRunId)
                .filter(run -> run.ontologyId().equals(ontologyId))
                .filter(run -> run.draftOwnerActorId().equals(actor.actorId()))
                .orElseThrow(() -> new OntologyDraftValidationRunNotFoundException(validationRunId));
    }

}
