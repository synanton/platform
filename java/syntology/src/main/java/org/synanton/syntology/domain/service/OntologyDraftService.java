package org.synanton.syntology.domain.service;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.synanton.syntology.domain.model.ontology.OntologyDraft;
import org.synanton.syntology.domain.model.ontology.OntologyDraftContent;
import org.synanton.syntology.domain.model.ontology.OntologyDraftDiagnostic;
import org.synanton.syntology.domain.port.out.MetadataRepository;
import org.synanton.syntology.domain.port.out.OntologyDraftRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/** Tenant/owner-scoped ontology draft creation, retrieval and optimistic-concurrency edits. */
@Service
public class OntologyDraftService {
    private final OntologyDraftRepository draftRepository;
    private final MetadataRepository metadataRepository;
    private final ProjectAuthorizationService authorizationService;
    private final OntologyDraftValidator validator;
    private final Clock clock;

    public OntologyDraftService(
            OntologyDraftRepository draftRepository,
            MetadataRepository metadataRepository,
            ProjectAuthorizationService authorizationService,
            OntologyDraftValidator validator,
            Clock clock
    ) {
        this.draftRepository = draftRepository;
        this.metadataRepository = metadataRepository;
        this.authorizationService = authorizationService;
        this.validator = validator;
        this.clock = clock;
    }

    @Transactional
    public OntologyDraft createOntologyDraft(String ontologyId, OntologyDraftContent content) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        validateOntologyId(ontologyId);
        var existingDraft = draftRepository.findDraft(actor.tenantId(), ontologyId);
        if (existingDraft.isPresent()) {
            throw draftExistsOrHide(actor, ontologyId, existingDraft.get());
        }
        if (metadataRepository.findAll(actor.tenantId()).stream()
                .anyMatch(version -> ontologyId.equals(version.ontologyId()))) {
            throw new OntologyAuthoringConflictException(
                    "Ontology identity already has published release history; create a draft for it explicitly");
        }
        return insertNewDraft(actor, ontologyId, content);
    }

    @Transactional
    public OntologyDraft createDraftForExisting(String ontologyId, OntologyDraftContent content) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        validateOntologyId(ontologyId);
        boolean hasRelease = metadataRepository.findAll(actor.tenantId()).stream()
                .anyMatch(version -> ontologyId.equals(version.ontologyId()));
        if (!hasRelease) {
            throw new OntologyDraftNotFoundException(ontologyId);
        }
        var existingDraft = draftRepository.findDraftForUpdate(actor.tenantId(), ontologyId);
        if (existingDraft.isPresent()) {
            throw draftExistsOrHide(actor, ontologyId, existingDraft.get());
        }
        return insertNewDraft(actor, ontologyId, content);
    }

    public OntologyDraft getDraft(String ontologyId) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        return ownedDraft(actor, ontologyId, draftRepository.findDraft(actor.tenantId(), ontologyId));
    }

    @Transactional
    public OntologyDraft updateDraft(String ontologyId, long expectedRevision, OntologyDraftContent content) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        OntologyDraft current = ownedDraft(
                actor, ontologyId, draftRepository.findDraftForUpdate(actor.tenantId(), ontologyId));
        if (current.revision() != expectedRevision) {
            throw new OntologyAuthoringConflictException(
                    "Expected draft revision " + expectedRevision + " but current revision is "
                            + current.revision());
        }
        Instant now = clock.instant();
        OntologyDraft candidate = new OntologyDraft(
                actor.tenantId(), ontologyId, actor.actorId(), current.revision() + 1,
                content.name(), content.description(), content.namespaces(), content.classes(),
                content.properties(), current.createdBy(), actor.actorId(), current.createdAt(), now);
        validate(candidate);
        if (!draftRepository.updateDraft(
                actor.tenantId(), ontologyId, actor.actorId(), expectedRevision, candidate)) {
            throw new OntologyAuthoringConflictException("Ontology draft changed concurrently");
        }
        return draftRepository.findDraft(actor.tenantId(), ontologyId)
                .orElseThrow(() -> new DataAccessResourceFailureException(
                        "Persisted ontology draft could not be read"));
    }

    private OntologyDraft insertNewDraft(
            ProjectAuthorizationService.Actor actor, String ontologyId, OntologyDraftContent content) {
        Instant now = clock.instant();
        OntologyDraft draft = new OntologyDraft(
                actor.tenantId(), ontologyId, actor.actorId(), 1,
                content.name(), content.description(), content.namespaces(), content.classes(),
                content.properties(), actor.actorId(), actor.actorId(), now, now);
        validate(draft);
        if (!draftRepository.insertDraft(draft)) {
            var existing = draftRepository.findDraft(actor.tenantId(), ontologyId);
            throw existing
                    .<RuntimeException>map(found -> draftExistsOrHide(actor, ontologyId, found))
                    .orElseGet(() -> new OntologyAuthoringConflictException(
                            "Ontology draft already exists: " + ontologyId));
        }
        return draftRepository.findDraft(actor.tenantId(), ontologyId)
                .orElseThrow(() -> new DataAccessResourceFailureException(
                        "Persisted ontology draft could not be read"));
    }

    private static RuntimeException draftExistsOrHide(
            ProjectAuthorizationService.Actor actor, String ontologyId, OntologyDraft existing) {
        if (!existing.ownerActorId().equals(actor.actorId())) {
            return new OntologyDraftNotFoundException(ontologyId);
        }
        return new OntologyAuthoringConflictException(
                "Ontology draft already exists: " + ontologyId);
    }

    private static OntologyDraft ownedDraft(
            ProjectAuthorizationService.Actor actor,
            String ontologyId,
            java.util.Optional<OntologyDraft> found
    ) {
        return found
                .filter(draft -> draft.ownerActorId().equals(actor.actorId()))
                .orElseThrow(() -> new OntologyDraftNotFoundException(ontologyId));
    }

    private void validate(OntologyDraft candidate) {
        List<OntologyDraftDiagnostic> diagnostics = validator.validate(candidate);
        if (!diagnostics.isEmpty()) {
            throw new OntologyDraftValidationException(diagnostics);
        }
    }

    private static void validateOntologyId(String ontologyId) {
        if (!OntologyDraftValidator.isValidOntologyId(ontologyId)) {
            throw new IllegalArgumentException(
                    "ontologyId must be a URI-safe identifier of at most 64 characters");
        }
    }
}
