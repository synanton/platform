package org.synanton.syntology.domain.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.synanton.syntology.domain.model.ontology.OntologyBinding;
import org.synanton.syntology.domain.model.ontology.OntologyBindingAuditEvent;
import org.synanton.syntology.domain.model.ontology.OntologyBindingOperation;
import org.synanton.syntology.domain.model.ontology.OntologyBindingRevision;
import org.synanton.syntology.domain.model.ontology.OntologyBindingScopeType;
import org.synanton.syntology.domain.model.ontology.OntologyBindingState;
import org.synanton.syntology.domain.model.project.ProjectReleaseModule;
import org.synanton.syntology.domain.port.out.OntologyBindingRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Authoritative persistent binding lifecycle, immutable revision history, and transactional audit. */
@Service
public class OntologyBindingService {
    public static final int MAX_PROFILE_LENGTH = 128;
    public static final int MAX_REASON_LENGTH = 512;

    private final OntologyBindingRepository repository;
    private final ProjectAuthorizationService authorizationService;
    private final ProjectReleaseService projectReleaseService;
    private final Clock clock;

    public OntologyBindingService(
            OntologyBindingRepository repository,
            ProjectAuthorizationService authorizationService,
            ProjectReleaseService projectReleaseService,
            Clock clock
    ) {
        this.repository = repository;
        this.authorizationService = authorizationService;
        this.projectReleaseService = projectReleaseService;
        this.clock = clock;
    }

    @Transactional
    public OntologyBindingRevision createWorkspaceDefault(
            String projectReleaseId,
            String expectedProjectReleaseDigest,
            String ontologyId,
            String expectedOntologyReleaseId,
            String expectedOntologyReleaseDigest,
            String profileId,
            String reason
    ) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        String scopeKey = actor.tenantId();
        String bindingId = ProjectIdentity.ontologyBindingId(
                actor.tenantId(), OntologyBindingScopeType.WORKSPACE_DEFAULT.name(),
                scopeKey).toString();
        Optional<OntologyBinding> existing = repository.findBindingByScope(
                actor.tenantId(), OntologyBindingScopeType.WORKSPACE_DEFAULT, scopeKey);
        if (existing.isPresent()) {
            if (!existing.get().ownerActorId().equals(actor.actorId())) {
                throw notFound();
            }
            throw new OntologyBindingException("BINDING_CONFLICT",
                    "Workspace default binding already exists");
        }
        ValidatedTarget target = validateTarget(
                actor, projectReleaseId, expectedProjectReleaseDigest, ontologyId,
                expectedOntologyReleaseId, expectedOntologyReleaseDigest);
        String normalizedProfile = normalizeProfile(profileId);
        String normalizedReason = normalizeReason(reason);
        Instant now = clock.instant();
        OntologyBinding head = new OntologyBinding(
                actor.tenantId(), bindingId, OntologyBindingScopeType.WORKSPACE_DEFAULT,
                scopeKey, actor.actorId(), 1L, OntologyBindingState.ACTIVE, now, now);
        if (!repository.insertBinding(head)) {
            Optional<OntologyBinding> raced = repository.findBindingByScope(
                    actor.tenantId(), OntologyBindingScopeType.WORKSPACE_DEFAULT, scopeKey);
            if (raced.isPresent() && !raced.get().ownerActorId().equals(actor.actorId())) {
                throw notFound();
            }
            throw new OntologyBindingException("BINDING_CONFLICT",
                    "Workspace default binding was created concurrently");
        }
        OntologyBindingRevision revision = new OntologyBindingRevision(
                actor.tenantId(), bindingId, 1L, OntologyBindingScopeType.WORKSPACE_DEFAULT,
                scopeKey, OntologyBindingState.ACTIVE, target.projectReleaseId(),
                target.projectReleaseDigest(), target.ontologyId(), target.ontologyReleaseId(),
                target.ontologyReleaseDigest(), normalizedProfile, actor.actorId(),
                actor.actorId(), normalizedReason, now);
        if (!repository.insertRevision(revision)) {
            throw new OntologyBindingException("BINDING_CONFLICT",
                    "Binding revision was created concurrently");
        }
        appendAudit(actor.tenantId(), bindingId, 1L, OntologyBindingOperation.CREATE,
                actor.actorId(), null, null, OntologyBindingState.ACTIVE, target,
                normalizedReason, now);
        return revision;
    }

    @Transactional
    public OntologyBindingRevision updateBinding(
            String bindingId,
            long expectedRevision,
            String projectReleaseId,
            String expectedProjectReleaseDigest,
            String ontologyId,
            String expectedOntologyReleaseId,
            String expectedOntologyReleaseDigest,
            String profileId,
            String reason
    ) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        OntologyBinding head = ownedBindingForUpdate(actor, bindingId);
        requireExpectedRevision(head, expectedRevision);
        if (head.state() != OntologyBindingState.ACTIVE) {
            throw new OntologyBindingException("BINDING_NOT_ACTIVE",
                    "Only an active binding can be updated");
        }
        ValidatedTarget target = validateTarget(
                actor, projectReleaseId, expectedProjectReleaseDigest, ontologyId,
                expectedOntologyReleaseId, expectedOntologyReleaseDigest);
        return commitNextRevision(actor, head, target, normalizeProfile(profileId),
                normalizeReason(reason), OntologyBindingOperation.UPDATE,
                OntologyBindingState.ACTIVE);
    }

    @Transactional
    public OntologyBindingRevision revokeBinding(
            String bindingId,
            long expectedRevision,
            String reason
    ) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        OntologyBinding head = ownedBindingForUpdate(actor, bindingId);
        requireExpectedRevision(head, expectedRevision);
        if (head.state() != OntologyBindingState.ACTIVE) {
            throw new OntologyBindingException("BINDING_NOT_ACTIVE",
                    "Only an active binding can be revoked");
        }
        OntologyBindingRevision current = repository.findRevision(
                        actor.tenantId(), bindingId, head.currentRevision())
                .orElseThrow(() -> new IllegalStateException(
                        "Current binding revision is missing: " + bindingId));
        ValidatedTarget retained = new ValidatedTarget(
                current.projectReleaseId(), current.projectReleaseDigest(), current.ontologyId(),
                current.ontologyReleaseId(), current.ontologyReleaseDigest());
        return commitNextRevision(actor, head, retained, current.profileId(),
                normalizeReason(reason), OntologyBindingOperation.REVOKE,
                OntologyBindingState.REVOKED);
    }

    @Transactional
    public OntologyBindingRevision reactivateBinding(
            String bindingId,
            long expectedRevision,
            String projectReleaseId,
            String expectedProjectReleaseDigest,
            String ontologyId,
            String expectedOntologyReleaseId,
            String expectedOntologyReleaseDigest,
            String profileId,
            String reason
    ) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        OntologyBinding head = ownedBindingForUpdate(actor, bindingId);
        requireExpectedRevision(head, expectedRevision);
        if (head.state() != OntologyBindingState.REVOKED) {
            throw new OntologyBindingException("BINDING_NOT_ACTIVE",
                    "Only a revoked binding can be reactivated");
        }
        ValidatedTarget target = validateTarget(
                actor, projectReleaseId, expectedProjectReleaseDigest, ontologyId,
                expectedOntologyReleaseId, expectedOntologyReleaseDigest);
        return commitNextRevision(actor, head, target, normalizeProfile(profileId),
                normalizeReason(reason), OntologyBindingOperation.REACTIVATE,
                OntologyBindingState.ACTIVE);
    }

    public OntologyBinding getBinding(String bindingId) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        return ownedBinding(actor, bindingId);
    }

    public List<OntologyBinding> listBindings() {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        return repository.listBindings(actor.tenantId(), actor.actorId());
    }

    public List<OntologyBindingRevision> listRevisions(String bindingId) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        ownedBinding(actor, bindingId);
        return repository.listRevisions(actor.tenantId(), bindingId);
    }

    public OntologyBindingRevision getRevision(String bindingId, long revision) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        ownedBinding(actor, bindingId);
        return repository.findRevision(actor.tenantId(), bindingId, revision)
                .orElseThrow(OntologyBindingService::notFound);
    }

    public List<OntologyBindingAuditEvent> listAudit(String bindingId) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        ownedBinding(actor, bindingId);
        return repository.listAudit(actor.tenantId(), bindingId);
    }

    private OntologyBindingRevision commitNextRevision(
            ProjectAuthorizationService.Actor actor,
            OntologyBinding head,
            ValidatedTarget target,
            String profileId,
            String reason,
            OntologyBindingOperation operation,
            OntologyBindingState nextState
    ) {
        Instant now = clock.instant();
        long nextRevision = head.currentRevision() + 1;
        OntologyBindingRevision revision = new OntologyBindingRevision(
                actor.tenantId(), head.bindingId(), nextRevision, head.scopeType(),
                head.scopeKey(), nextState, target.projectReleaseId(),
                target.projectReleaseDigest(), target.ontologyId(), target.ontologyReleaseId(),
                target.ontologyReleaseDigest(), profileId, head.ownerActorId(),
                actor.actorId(), reason, now);
        if (!repository.insertRevision(revision)) {
            throw new OntologyBindingException("BINDING_CONFLICT",
                    "Binding revision already exists");
        }
        if (!repository.advanceHead(actor.tenantId(), head.bindingId(), head.ownerActorId(),
                head.currentRevision(), nextRevision, nextState, now)) {
            throw new OntologyBindingException("BINDING_CONFLICT",
                    "Binding head changed concurrently");
        }
        appendAudit(actor.tenantId(), head.bindingId(), nextRevision, operation,
                actor.actorId(), head.currentRevision(), head.state(), nextState, target,
                reason, now);
        return revision;
    }

    private void appendAudit(
            String tenantId,
            String bindingId,
            long revision,
            OntologyBindingOperation operation,
            String actorId,
            Long previousRevision,
            OntologyBindingState previousState,
            OntologyBindingState newState,
            ValidatedTarget target,
            String reason,
            Instant occurredAt
    ) {
        String eventId = ProjectIdentity.ontologyBindingAuditEventId(
                tenantId, bindingId, revision, operation.name()).toString();
        OntologyBindingAuditEvent event = new OntologyBindingAuditEvent(
                tenantId, eventId, bindingId, revision, operation, actorId, previousRevision,
                previousState, newState, OntologyBindingAuditEvent.OUTCOME_COMMITTED,
                target.projectReleaseId(), target.projectReleaseDigest(), target.ontologyId(),
                target.ontologyReleaseId(), target.ontologyReleaseDigest(), reason, occurredAt);
        if (!repository.insertAudit(event)) {
            throw new OntologyBindingException("BINDING_CONFLICT",
                    "Binding audit event already exists");
        }
    }

    private ValidatedTarget validateTarget(
            ProjectAuthorizationService.Actor actor,
            String projectReleaseId,
            String expectedProjectReleaseDigest,
            String ontologyId,
            String expectedOntologyReleaseId,
            String expectedOntologyReleaseDigest
    ) {
        if (projectReleaseId == null || projectReleaseId.isBlank()
                || ontologyId == null || ontologyId.isBlank()
                || expectedProjectReleaseDigest == null || expectedProjectReleaseDigest.isBlank()
                || expectedOntologyReleaseId == null || expectedOntologyReleaseId.isBlank()
                || expectedOntologyReleaseDigest == null
                || expectedOntologyReleaseDigest.isBlank()) {
            throw new OntologyBindingException("BINDING_TARGET_INVALID",
                    "Exact project release and ontology module target fields are required");
        }
        ProjectReleaseModule module;
        try {
            module = projectReleaseService.resolveModule(
                    actor.tenantId(), actor.actorId(), projectReleaseId, ontologyId);
        } catch (ProjectReleaseModuleNotFoundException failure) {
            throw new OntologyBindingException("BINDING_ONTOLOGY_MODULE_NOT_FOUND",
                    "Ontology module is not available in the project release");
        } catch (ProjectNotFoundException failure) {
            throw new OntologyBindingException("BINDING_PROJECT_RELEASE_NOT_FOUND",
                    "Project release is not available");
        }
        if (!module.projectReleaseDigest().equals(expectedProjectReleaseDigest)
                || !module.ontologyReleaseId().equals(expectedOntologyReleaseId)
                || !module.ontologyReleaseDigest().equals(expectedOntologyReleaseDigest)) {
            throw new OntologyBindingException("BINDING_DIGEST_MISMATCH",
                    "Resolved project release or ontology module digests do not match the request");
        }
        return new ValidatedTarget(module.projectReleaseId(), module.projectReleaseDigest(),
                module.ontologyId(), module.ontologyReleaseId(), module.ontologyReleaseDigest());
    }

    private OntologyBinding ownedBindingForUpdate(
            ProjectAuthorizationService.Actor actor, String bindingId) {
        if (bindingId == null || bindingId.isBlank()) {
            throw notFound();
        }
        return repository.findBindingForUpdate(actor.tenantId(), bindingId)
                .filter(binding -> binding.ownerActorId().equals(actor.actorId()))
                .orElseThrow(OntologyBindingService::notFound);
    }

    private OntologyBinding ownedBinding(
            ProjectAuthorizationService.Actor actor, String bindingId) {
        if (bindingId == null || bindingId.isBlank()) {
            throw notFound();
        }
        return repository.findBinding(actor.tenantId(), bindingId)
                .filter(binding -> binding.ownerActorId().equals(actor.actorId()))
                .orElseThrow(OntologyBindingService::notFound);
    }

    private static void requireExpectedRevision(OntologyBinding head, long expectedRevision) {
        if (expectedRevision < 1 || head.currentRevision() != expectedRevision) {
            throw new OntologyBindingException("BINDING_CONFLICT",
                    "Binding revision does not match the current head");
        }
    }

    private static String normalizeProfile(String profileId) {
        if (profileId == null || profileId.isBlank()) {
            return null;
        }
        if (profileId.length() > MAX_PROFILE_LENGTH) {
            throw new OntologyBindingException("BINDING_TARGET_INVALID",
                    "Binding profile identifier exceeds " + MAX_PROFILE_LENGTH + " characters");
        }
        return profileId;
    }

    private static String normalizeReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return null;
        }
        if (reason.length() > MAX_REASON_LENGTH) {
            throw new OntologyBindingException("BINDING_TARGET_INVALID",
                    "Change reason exceeds " + MAX_REASON_LENGTH + " characters");
        }
        return reason;
    }

    private static OntologyBindingException notFound() {
        return new OntologyBindingException("RESOURCE_NOT_FOUND", "Ontology binding not found");
    }

    private record ValidatedTarget(
            String projectReleaseId,
            String projectReleaseDigest,
            String ontologyId,
            String ontologyReleaseId,
            String ontologyReleaseDigest
    ) {
    }
}
