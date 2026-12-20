package org.synanton.syntology.domain.service;

import org.springframework.stereotype.Service;
import org.synanton.syntology.domain.model.OntologyVersion;
import org.synanton.syntology.domain.model.ontology.OntologyBinding;
import org.synanton.syntology.domain.model.ontology.OntologyBindingResolution;
import org.synanton.syntology.domain.model.ontology.OntologyBindingResolutionCandidate;
import org.synanton.syntology.domain.model.ontology.OntologyBindingResolutionCandidateOutcome;
import org.synanton.syntology.domain.model.ontology.OntologyBindingResolutionException;
import org.synanton.syntology.domain.model.ontology.OntologyBindingResolutionRequest;
import org.synanton.syntology.domain.model.ontology.OntologyBindingResolutionSource;
import org.synanton.syntology.domain.model.ontology.OntologyBindingRevision;
import org.synanton.syntology.domain.model.ontology.OntologyBindingScopeType;
import org.synanton.syntology.domain.model.ontology.OntologyBindingSelection;
import org.synanton.syntology.domain.model.ontology.OntologyBindingState;
import org.synanton.syntology.domain.model.project.ProjectReleaseModule;
import org.synanton.syntology.domain.port.out.MetadataRepository;
import org.synanton.syntology.domain.port.out.OntologyBindingRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Deterministic, side-effect-free ontology binding resolver implementing the frozen #896 v1 contract.
 *
 * <p>Resolution never writes binding/audit/activation state and never consults a mutable project head.</p>
 */
@Service
public class OntologyBindingResolver {
    public static final String CONTRACT_VERSION = "ontology-binding-resolution-v1";
    private static final String SLOT_EXPLICIT = "EXPLICIT";
    private static final String SLOT_WORKSPACE = "WORKSPACE_DEFAULT";
    private static final String SLOT_LEGACY = "LEGACY_ACTIVE_DEFAULT";

    private final OntologyBindingRepository bindingRepository;
    private final ProjectReleaseService projectReleaseService;
    private final MetadataRepository metadataRepository;
    private final ProjectAuthorizationService authorizationService;

    public OntologyBindingResolver(
            OntologyBindingRepository bindingRepository,
            ProjectReleaseService projectReleaseService,
            MetadataRepository metadataRepository,
            ProjectAuthorizationService authorizationService
    ) {
        this.bindingRepository = bindingRepository;
        this.projectReleaseService = projectReleaseService;
        this.metadataRepository = metadataRepository;
        this.authorizationService = authorizationService;
    }

    public OntologyBindingResolution resolve(OntologyBindingResolutionRequest request) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        OntologyBindingResolutionRequest effective = request == null
                ? new OntologyBindingResolutionRequest(null, null, null) : request;
        List<OntologyBindingResolutionCandidate> trace = new ArrayList<>();

        Optional<OntologyBindingResolution> explicit =
                resolveExplicit(actor, effective, trace);
        if (explicit.isPresent()) {
            return explicit.get();
        }

        Optional<OntologyBindingResolution> workspace =
                resolveWorkspace(actor, trace);
        if (workspace.isPresent()) {
            return workspace.get();
        }

        return resolveLegacyActive(actor, effective, trace);
    }

    private Optional<OntologyBindingResolution> resolveExplicit(
            ProjectAuthorizationService.Actor actor,
            OntologyBindingResolutionRequest request,
            List<OntologyBindingResolutionCandidate> trace
    ) {
        OntologyBindingSelection perRun = request.perRunSelection();
        OntologyBindingSelection legacy = request.legacyProcessSelection();
        if (perRun == null && legacy == null) {
            trace.add(OntologyBindingResolutionCandidate.notConfigured(
                    SLOT_EXPLICIT, OntologyBindingResolutionSource.EXPLICIT_RUN));
            return Optional.empty();
        }
        ResolvedTarget perRunTarget = null;
        ResolvedTarget legacyTarget = null;
        if (perRun != null) {
            perRunTarget = resolveExplicitTarget(
                    actor, perRun, SLOT_EXPLICIT,
                    OntologyBindingResolutionSource.EXPLICIT_RUN, trace);
        }
        if (legacy != null) {
            legacyTarget = resolveExplicitTarget(
                    actor, legacy, SLOT_EXPLICIT,
                    OntologyBindingResolutionSource.EXPLICIT_PROJECT_RELEASE, trace);
        }
        OntologyBindingResolutionSource source;
        ResolvedTarget target;
        if (perRunTarget != null && legacyTarget != null) {
            if (!perRunTarget.equals(legacyTarget)) {
                OntologyBindingResolutionCandidate ambiguous =
                        OntologyBindingResolutionCandidate.rejected(
                                SLOT_EXPLICIT, null, "BINDING_AMBIGUOUS",
                                "Explicit run and legacy process selections disagree",
                                null, null, null, null, null, null, null, null, null);
                trace.add(ambiguous);
                throw failure("BINDING_AMBIGUOUS",
                        "Explicit selections identify different targets", trace);
            }
            source = OntologyBindingResolutionSource.EXPLICIT_RUN;
            target = perRunTarget;
        } else if (perRunTarget != null) {
            source = OntologyBindingResolutionSource.EXPLICIT_RUN;
            target = perRunTarget;
        } else {
            source = OntologyBindingResolutionSource.EXPLICIT_PROJECT_RELEASE;
            target = legacyTarget;
        }
        OntologyBindingResolutionCandidate selected =
                OntologyBindingResolutionCandidate.selected(
                        SLOT_EXPLICIT, source, null, null, null, null,
                        target.projectReleaseId(), target.projectReleaseDigest(),
                        target.ontologyId(), target.ontologyReleaseId(),
                        target.ontologyReleaseDigest());
        trace.add(selected);
        return Optional.of(new OntologyBindingResolution(
                source, null, null, null, null,
                target.projectReleaseId(), target.projectReleaseDigest(),
                target.ontologyId(), target.ontologyReleaseId(), target.ontologyReleaseDigest(),
                CONTRACT_VERSION, trace));
    }

    private ResolvedTarget resolveExplicitTarget(
            ProjectAuthorizationService.Actor actor,
            OntologyBindingSelection selection,
            String slot,
            OntologyBindingResolutionSource source,
            List<OntologyBindingResolutionCandidate> trace
    ) {
        if (blank(selection.projectReleaseId()) || blank(selection.ontologyId())) {
            trace.add(OntologyBindingResolutionCandidate.rejected(
                    slot, source, "BINDING_TARGET_INVALID",
                    "Explicit selection requires projectReleaseId and ontologyId",
                    null, null, null, null, null, null, null, null, null));
            throw failure("BINDING_TARGET_INVALID",
                    "Explicit selection requires exact project release and ontology IDs", trace);
        }
        if ((selection.ontologyReleaseId() == null) != (selection.ontologyReleaseDigest() == null)) {
            trace.add(OntologyBindingResolutionCandidate.rejected(
                    slot, source, "BINDING_TARGET_INVALID",
                    "Ontology release ID and digest must be supplied together",
                    null, null, null, null, null, null, selection.ontologyId(), null, null));
            throw failure("BINDING_TARGET_INVALID",
                    "Ontology release ID and digest expectations are incomplete", trace);
        }
        ProjectReleaseModule module;
        try {
            module = projectReleaseService.resolveModule(
                    actor.tenantId(), actor.actorId(), selection.projectReleaseId(),
                    selection.ontologyId());
        } catch (ProjectReleaseModuleNotFoundException failure) {
            trace.add(OntologyBindingResolutionCandidate.rejected(
                    slot, source, "BINDING_ONTOLOGY_MODULE_NOT_FOUND",
                    "Ontology module is not contained in the project release",
                    null, null, null, null, selection.projectReleaseId(), null,
                    selection.ontologyId(), null, null));
            throw failure("BINDING_ONTOLOGY_MODULE_NOT_FOUND",
                    "Ontology module is not available in the exact project release", trace);
        } catch (ProjectNotFoundException failure) {
            trace.add(OntologyBindingResolutionCandidate.redacted(
                    slot, source, OntologyBindingResolutionCandidateOutcome.UNAVAILABLE));
            throw failure("BINDING_PROJECT_RELEASE_NOT_FOUND",
                    "Project release is not available", trace);
        }
        if (selection.projectReleaseDigest() != null
                && !module.projectReleaseDigest().equals(selection.projectReleaseDigest())) {
            trace.add(OntologyBindingResolutionCandidate.rejected(
                    slot, source, "BINDING_DIGEST_MISMATCH",
                    "Project release digest does not match the resolved immutable release",
                    null, null, null, null, module.projectReleaseId(),
                    module.projectReleaseDigest(), module.ontologyId(),
                    module.ontologyReleaseId(), module.ontologyReleaseDigest()));
            throw failure("BINDING_DIGEST_MISMATCH",
                    "Project release digest does not match the exact release", trace);
        }
        if (selection.ontologyReleaseId() != null
                && (!module.ontologyReleaseId().equals(selection.ontologyReleaseId())
                || !module.ontologyReleaseDigest().equals(selection.ontologyReleaseDigest()))) {
            trace.add(OntologyBindingResolutionCandidate.rejected(
                    slot, source, "BINDING_DIGEST_MISMATCH",
                    "Ontology module release identity/digest does not match the resolved module",
                    null, null, null, null, module.projectReleaseId(),
                    module.projectReleaseDigest(), module.ontologyId(),
                    module.ontologyReleaseId(), module.ontologyReleaseDigest()));
            throw failure("BINDING_DIGEST_MISMATCH",
                    "Ontology module identity or digest does not match the exact release", trace);
        }
        return new ResolvedTarget(
                module.projectReleaseId(), module.projectReleaseDigest(), module.ontologyId(),
                module.ontologyReleaseId(), module.ontologyReleaseDigest());
    }

    private Optional<OntologyBindingResolution> resolveWorkspace(
            ProjectAuthorizationService.Actor actor,
            List<OntologyBindingResolutionCandidate> trace
    ) {
        List<OntologyBinding> heads = bindingRepository.findBindingsByScope(
                actor.tenantId(), OntologyBindingScopeType.WORKSPACE_DEFAULT, actor.tenantId());
        if (heads.isEmpty()) {
            trace.add(OntologyBindingResolutionCandidate.notConfigured(
                    SLOT_WORKSPACE, OntologyBindingResolutionSource.WORKSPACE_DEFAULT));
            return Optional.empty();
        }
        if (heads.size() > 1) {
            trace.add(OntologyBindingResolutionCandidate.rejected(
                    SLOT_WORKSPACE, OntologyBindingResolutionSource.WORKSPACE_DEFAULT,
                    "BINDING_AMBIGUOUS", "Multiple workspace-default binding heads exist",
                    OntologyBindingScopeType.WORKSPACE_DEFAULT, actor.tenantId(),
                    null, null, null, null, null, null, null));
            throw failure("BINDING_AMBIGUOUS",
                    "Workspace default binding is ambiguous", trace);
        }
        OntologyBinding head = heads.getFirst();
        Optional<OntologyBindingRevision> revisionOpt = bindingRepository.findRevision(
                actor.tenantId(), head.bindingId(), head.currentRevision());
        if (head.state() == OntologyBindingState.REVOKED) {
            OntologyBindingRevision retained = revisionOpt.orElse(null);
            trace.add(OntologyBindingResolutionCandidate.rejected(
                    SLOT_WORKSPACE, OntologyBindingResolutionSource.WORKSPACE_DEFAULT,
                    "BINDING_REVOKED", "Workspace default binding is revoked",
                    head.scopeType(), head.scopeKey(), head.bindingId(),
                    head.currentRevision(),
                    retained == null ? null : retained.projectReleaseId(),
                    retained == null ? null : retained.projectReleaseDigest(),
                    retained == null ? null : retained.ontologyId(),
                    retained == null ? null : retained.ontologyReleaseId(),
                    retained == null ? null : retained.ontologyReleaseDigest()));
            throw failure("BINDING_REVOKED",
                    "Workspace default binding is revoked", trace);
        }
        if (revisionOpt.isEmpty()) {
            trace.add(OntologyBindingResolutionCandidate.rejected(
                    SLOT_WORKSPACE, OntologyBindingResolutionSource.WORKSPACE_DEFAULT,
                    "BINDING_AMBIGUOUS", "Current workspace binding revision is missing",
                    head.scopeType(), head.scopeKey(), head.bindingId(), head.currentRevision(),
                    null, null, null, null, null));
            throw failure("BINDING_AMBIGUOUS",
                    "Workspace default binding state is inconsistent", trace);
        }
        OntologyBindingRevision revision = revisionOpt.get();
        if (revision.state() != head.state()
                || revision.scopeType() != head.scopeType()
                || !revision.scopeKey().equals(head.scopeKey())) {
            trace.add(OntologyBindingResolutionCandidate.rejected(
                    SLOT_WORKSPACE, OntologyBindingResolutionSource.WORKSPACE_DEFAULT,
                    "BINDING_AMBIGUOUS", "Binding head and current revision are inconsistent",
                    head.scopeType(), head.scopeKey(), head.bindingId(), head.currentRevision(),
                    revision.projectReleaseId(), revision.projectReleaseDigest(),
                    revision.ontologyId(), revision.ontologyReleaseId(),
                    revision.ontologyReleaseDigest()));
            throw failure("BINDING_AMBIGUOUS",
                    "Workspace default binding state is inconsistent", trace);
        }
        ResolvedTarget target = validateStoredTarget(actor, head, revision, trace);
        trace.add(OntologyBindingResolutionCandidate.selected(
                SLOT_WORKSPACE, OntologyBindingResolutionSource.WORKSPACE_DEFAULT,
                head.scopeType(), head.scopeKey(), head.bindingId(), revision.revision(),
                target.projectReleaseId(), target.projectReleaseDigest(), target.ontologyId(),
                target.ontologyReleaseId(), target.ontologyReleaseDigest()));
        return Optional.of(new OntologyBindingResolution(
                OntologyBindingResolutionSource.WORKSPACE_DEFAULT, head.scopeType(),
                head.scopeKey(), head.bindingId(), revision.revision(),
                target.projectReleaseId(), target.projectReleaseDigest(), target.ontologyId(),
                target.ontologyReleaseId(), target.ontologyReleaseDigest(),
                CONTRACT_VERSION, trace));
    }

    private ResolvedTarget validateStoredTarget(
            ProjectAuthorizationService.Actor actor,
            OntologyBinding head,
            OntologyBindingRevision revision,
            List<OntologyBindingResolutionCandidate> trace
    ) {
        ProjectReleaseModule module;
        try {
            module = projectReleaseService.resolveModule(
                    actor.tenantId(), actor.actorId(), revision.projectReleaseId(),
                    revision.ontologyId());
        } catch (ProjectReleaseModuleNotFoundException failure) {
            trace.add(OntologyBindingResolutionCandidate.rejected(
                    SLOT_WORKSPACE, OntologyBindingResolutionSource.WORKSPACE_DEFAULT,
                    "BINDING_ONTOLOGY_MODULE_NOT_FOUND",
                    "Ontology module is not contained in the configured project release",
                    head.scopeType(), head.scopeKey(), head.bindingId(), revision.revision(),
                    revision.projectReleaseId(), revision.projectReleaseDigest(),
                    revision.ontologyId(), null, null));
            throw failure("BINDING_ONTOLOGY_MODULE_NOT_FOUND",
                    "Ontology module is not available in the configured exact project release",
                    trace);
        } catch (ProjectNotFoundException failure) {
            trace.add(OntologyBindingResolutionCandidate.redacted(
                    SLOT_WORKSPACE, OntologyBindingResolutionSource.WORKSPACE_DEFAULT,
                    OntologyBindingResolutionCandidateOutcome.UNAVAILABLE));
            throw failure("BINDING_PROJECT_RELEASE_NOT_FOUND",
                    "Configured project release is not available", trace);
        }
        if (!module.projectReleaseId().equals(revision.projectReleaseId())
                || !module.projectReleaseDigest().equals(revision.projectReleaseDigest())
                || !module.ontologyId().equals(revision.ontologyId())
                || !module.ontologyReleaseId().equals(revision.ontologyReleaseId())
                || !module.ontologyReleaseDigest().equals(revision.ontologyReleaseDigest())) {
            trace.add(OntologyBindingResolutionCandidate.rejected(
                    SLOT_WORKSPACE, OntologyBindingResolutionSource.WORKSPACE_DEFAULT,
                    "BINDING_DIGEST_MISMATCH",
                    "Configured binding target does not match the exact immutable release/module",
                    head.scopeType(), head.scopeKey(), head.bindingId(), revision.revision(),
                    module.projectReleaseId(), module.projectReleaseDigest(), module.ontologyId(),
                    module.ontologyReleaseId(), module.ontologyReleaseDigest()));
            throw failure("BINDING_DIGEST_MISMATCH",
                    "Configured binding target no longer matches exact release evidence", trace);
        }
        return new ResolvedTarget(
                module.projectReleaseId(), module.projectReleaseDigest(), module.ontologyId(),
                module.ontologyReleaseId(), module.ontologyReleaseDigest());
    }

    private OntologyBindingResolution resolveLegacyActive(
            ProjectAuthorizationService.Actor actor,
            OntologyBindingResolutionRequest request,
            List<OntologyBindingResolutionCandidate> trace
    ) {
        String ontologyId = blank(request.legacyDefaultOntologyId())
                ? OntologyVersion.DEFAULT_ONTOLOGY_ID
                : request.legacyDefaultOntologyId();
        Optional<OntologyVersion> active = metadataRepository.findActive(actor.tenantId(), ontologyId)
                .filter(version -> !blank(version.releaseId()));
        if (active.isEmpty()) {
            trace.add(OntologyBindingResolutionCandidate.rejected(
                    SLOT_LEGACY, OntologyBindingResolutionSource.LEGACY_ACTIVE_DEFAULT,
                    "RESOURCE_NOT_FOUND", "No legacy active ontology release is available",
                    null, null, null, null, null, null, ontologyId, null, null));
            throw failure("RESOURCE_NOT_FOUND",
                    "No legacy active ontology release is available", trace);
        }
        OntologyVersion version = active.get();
        trace.add(OntologyBindingResolutionCandidate.selected(
                SLOT_LEGACY, OntologyBindingResolutionSource.LEGACY_ACTIVE_DEFAULT,
                null, null, null, null, null, null, ontologyId, version.releaseId(),
                version.releaseDigest()));
        return new OntologyBindingResolution(
                OntologyBindingResolutionSource.LEGACY_ACTIVE_DEFAULT,
                null, null, null, null, null, null, ontologyId, version.releaseId(),
                version.releaseDigest(), CONTRACT_VERSION, trace);
    }

    private static OntologyBindingResolutionException failure(
            String code,
            String message,
            List<OntologyBindingResolutionCandidate> trace
    ) {
        return new OntologyBindingResolutionException(
                code, message, CONTRACT_VERSION, trace);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private record ResolvedTarget(
            String projectReleaseId,
            String projectReleaseDigest,
            String ontologyId,
            String ontologyReleaseId,
            String ontologyReleaseDigest
    ) {
    }
}
