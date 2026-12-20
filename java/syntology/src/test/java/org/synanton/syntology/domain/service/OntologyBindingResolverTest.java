package org.synanton.syntology.domain.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OntologyBindingResolverTest {
    private static final String TENANT = "tenant-a";
    private static final String ACTOR = "actor:resolver";
    private static final String PROJECT_DIGEST = "sha256:" + "1".repeat(64);
    private static final String RELEASE_A = "release:ontology-a:1";
    private static final String RELEASE_B = "release:ontology-b:1";
    private static final String ONTOLOGY_DIGEST_A = "sha256:" + "2".repeat(64);
    private static final String ONTOLOGY_DIGEST_B = "sha256:" + "3".repeat(64);

    private OntologyBindingRepository repository;
    private ProjectReleaseService projectReleaseService;
    private MetadataRepository metadataRepository;
    private OntologyBindingResolver resolver;

    @BeforeEach
    void setUp() {
        repository = mock(OntologyBindingRepository.class);
        projectReleaseService = mock(ProjectReleaseService.class);
        metadataRepository = mock(MetadataRepository.class);
        ProjectAuthorizationService authorization = mock(ProjectAuthorizationService.class);
        when(authorization.requireActor()).thenReturn(
                new ProjectAuthorizationService.Actor(TENANT, ACTOR));
        resolver = new OntologyBindingResolver(
                repository, projectReleaseService, metadataRepository, authorization);
    }

    @Test
    void explicitRunSelectionWinsWithoutConsultingWorkspaceOrLegacy() {
        when(projectReleaseService.resolveModule(TENANT, ACTOR, "project-a", "ontology-a"))
                .thenReturn(module("project-a", "ontology-a"));
        OntologyBindingSelection selection = new OntologyBindingSelection(
                "project-a", PROJECT_DIGEST, "ontology-a", RELEASE_A, ONTOLOGY_DIGEST_A);

        OntologyBindingResolution result = resolver.resolve(
                new OntologyBindingResolutionRequest("supply-chain", selection, null));

        assertThat(result.source()).isEqualTo(OntologyBindingResolutionSource.EXPLICIT_RUN);
        assertThat(result.scopeType()).isNull();
        assertThat(result.bindingId()).isNull();
        assertThat(result.bindingRevision()).isNull();
        assertThat(result.projectReleaseId()).isEqualTo("project-a");
        assertThat(result.projectReleaseDigest()).isEqualTo(PROJECT_DIGEST);
        assertThat(result.ontologyId()).isEqualTo("ontology-a");
        assertThat(result.ontologyReleaseId()).isEqualTo(RELEASE_A);
        assertThat(result.ontologyReleaseDigest()).isEqualTo(ONTOLOGY_DIGEST_A);
        assertThat(result.contractVersion()).isEqualTo(OntologyBindingResolver.CONTRACT_VERSION);
        assertThat(result.diagnostics()).singleElement().satisfies(candidate -> {
            assertThat(candidate.outcome()).isEqualTo(OntologyBindingResolutionCandidateOutcome.SELECTED);
            assertThat(candidate.source()).isEqualTo(OntologyBindingResolutionSource.EXPLICIT_RUN);
            assertThat(candidate.visibility()).isEqualTo("VISIBLE");
        });
        verifyNoInteractions(repository, metadataRepository);
    }

    @Test
    void legacyExplicitSelectionIsDistinguishableAndIdenticalPairResolvesAsExplicitRun() {
        when(projectReleaseService.resolveModule(TENANT, ACTOR, "project-a", "ontology-a"))
                .thenReturn(module("project-a", "ontology-a"));
        OntologyBindingSelection legacySelection = new OntologyBindingSelection(
                "project-a", "ontology-a");
        OntologyBindingResolution legacyResult = resolver.resolve(
                new OntologyBindingResolutionRequest(null, null, legacySelection));
        assertThat(legacyResult.source())
                .isEqualTo(OntologyBindingResolutionSource.EXPLICIT_PROJECT_RELEASE);
        assertThat(legacyResult.projectReleaseDigest()).isEqualTo(PROJECT_DIGEST);
        assertThat(legacyResult.ontologyReleaseDigest()).isEqualTo(ONTOLOGY_DIGEST_A);
        assertThat(legacyResult.diagnostics().getFirst().source())
                .isEqualTo(OntologyBindingResolutionSource.EXPLICIT_PROJECT_RELEASE);

        OntologyBindingSelection perRunSelection = new OntologyBindingSelection(
                "project-a", PROJECT_DIGEST, "ontology-a", RELEASE_A, ONTOLOGY_DIGEST_A);
        OntologyBindingResolution bothResult = resolver.resolve(
                new OntologyBindingResolutionRequest(null, perRunSelection, legacySelection));
        assertThat(bothResult.source()).isEqualTo(OntologyBindingResolutionSource.EXPLICIT_RUN);
        assertThat(bothResult.projectReleaseId()).isEqualTo("project-a");
        verifyNoInteractions(repository, metadataRepository);
    }

    @Test
    void conflictingExplicitSelectionsFailClosedAmbiguousWithNoFallback() {
        when(projectReleaseService.resolveModule(TENANT, ACTOR, "project-a", "ontology-a"))
                .thenReturn(module("project-a", "ontology-a"));
        when(projectReleaseService.resolveModule(TENANT, ACTOR, "project-b", "ontology-b"))
                .thenReturn(module("project-b", "ontology-b"));

        assertResolutionFailure(
                new OntologyBindingResolutionRequest(null,
                        new OntologyBindingSelection("project-a", "ontology-a"),
                        new OntologyBindingSelection("project-b", "ontology-b")),
                "BINDING_AMBIGUOUS");
        verifyNoInteractions(repository, metadataRepository);
    }

    @Test
    void malformedDigestMismatchAndRedactedUnavailableExplicitSelectionsFailClosed() {
        assertResolutionFailure(
                new OntologyBindingResolutionRequest(null,
                        new OntologyBindingSelection(null, null, "ontology-a", null, null), null),
                "BINDING_TARGET_INVALID");
        assertResolutionFailure(
                new OntologyBindingResolutionRequest(null,
                        new OntologyBindingSelection("project-a", null, "ontology-a",
                                RELEASE_A, null), null),
                "BINDING_TARGET_INVALID");

        when(projectReleaseService.resolveModule(TENANT, ACTOR, "project-a", "ontology-a"))
                .thenReturn(module("project-a", "ontology-a"));
        OntologyBindingResolutionException mismatch = failureFor(
                new OntologyBindingResolutionRequest(null,
                        new OntologyBindingSelection("project-a", "sha256:" + "f".repeat(64),
                                "ontology-a", RELEASE_A, ONTOLOGY_DIGEST_A), null));
        assertThat(mismatch.code()).isEqualTo("BINDING_DIGEST_MISMATCH");
        assertThat(mismatch.diagnostics().getLast().code()).isEqualTo("BINDING_DIGEST_MISMATCH");

        when(projectReleaseService.resolveModule(TENANT, ACTOR, "foreign-release", "foreign-ontology"))
                .thenThrow(new ProjectNotFoundException("release foreign-release not found"));
        OntologyBindingResolutionException hidden = failureFor(
                new OntologyBindingResolutionRequest(null,
                        new OntologyBindingSelection("foreign-release", "foreign-ontology"), null));
        assertThat(hidden.code()).isEqualTo("BINDING_PROJECT_RELEASE_NOT_FOUND");
        assertThat(hidden.getMessage()).doesNotContain("foreign-release");
        OntologyBindingResolutionCandidate candidate = hidden.diagnostics().getLast();
        assertThat(candidate.visibility()).isEqualTo("REDACTED");
        assertThat(candidate.outcome()).isEqualTo(OntologyBindingResolutionCandidateOutcome.UNAVAILABLE);
        assertThat(candidate.code()).isEqualTo("CANDIDATE_UNAVAILABLE");
        assertThat(candidate.projectReleaseId()).isNull();
        assertThat(candidate.projectReleaseDigest()).isNull();
        assertThat(candidate.ontologyId()).isNull();
        assertThat(candidate.ontologyReleaseId()).isNull();
        assertThat(candidate.ontologyReleaseDigest()).isNull();
        assertThat(candidate.bindingId()).isNull();
        verifyNoInteractions(repository, metadataRepository);
    }

    @Test
    void invalidHigherPrecedenceExplicitSelectionNeverFallsThroughToWorkspaceOrLegacy() {
        when(projectReleaseService.resolveModule(TENANT, ACTOR, "project-missing", "ontology-a"))
                .thenThrow(new ProjectReleaseModuleNotFoundException("module missing"));
        OntologyBindingResolutionException failure = failureFor(
                new OntologyBindingResolutionRequest("supply-chain",
                        new OntologyBindingSelection("project-missing", "ontology-a"),
                        new OntologyBindingSelection("project-a", "ontology-a")));

        assertThat(failure.code()).isEqualTo("BINDING_ONTOLOGY_MODULE_NOT_FOUND");
        assertThat(failure.diagnostics().getLast().outcome())
                .isEqualTo(OntologyBindingResolutionCandidateOutcome.REJECTED);
        verify(repository, never()).findBindingsByScope(anyString(), any(), anyString());
        verifyNoInteractions(metadataRepository);
    }

    @Test
    void workspaceDefaultResolvesExactCurrentRevisionWithoutCallingLegacy() {
        OntologyBinding head = head(OntologyBindingState.ACTIVE, 2);
        OntologyBindingRevision revision = revision(2, OntologyBindingState.ACTIVE);
        when(repository.findBindingsByScope(TENANT, OntologyBindingScopeType.WORKSPACE_DEFAULT, TENANT))
                .thenReturn(List.of(head));
        when(repository.findRevision(TENANT, head.bindingId(), 2)).thenReturn(Optional.of(revision));
        when(projectReleaseService.resolveModule(TENANT, ACTOR, "project-a", "ontology-a"))
                .thenReturn(module("project-a", "ontology-a"));

        OntologyBindingResolution first = resolver.resolve(
                new OntologyBindingResolutionRequest("supply-chain", null, null));
        OntologyBindingResolution repeated = resolver.resolve(
                new OntologyBindingResolutionRequest("supply-chain", null, null));

        assertThat(first).isEqualTo(repeated);
        assertThat(first.source()).isEqualTo(OntologyBindingResolutionSource.WORKSPACE_DEFAULT);
        assertThat(first.scopeType()).isEqualTo(OntologyBindingScopeType.WORKSPACE_DEFAULT);
        assertThat(first.scopeKey()).isEqualTo(TENANT);
        assertThat(first.bindingId()).isEqualTo(head.bindingId());
        assertThat(first.bindingRevision()).isEqualTo(2L);
        assertThat(first.projectReleaseId()).isEqualTo("project-a");
        assertThat(first.projectReleaseDigest()).isEqualTo(PROJECT_DIGEST);
        assertThat(first.ontologyId()).isEqualTo("ontology-a");
        assertThat(first.ontologyReleaseId()).isEqualTo(RELEASE_A);
        assertThat(first.ontologyReleaseDigest()).isEqualTo(ONTOLOGY_DIGEST_A);
        assertThat(first.diagnostics()).extracting(OntologyBindingResolutionCandidate::outcome)
                .containsExactly(OntologyBindingResolutionCandidateOutcome.NOT_CONFIGURED,
                        OntologyBindingResolutionCandidateOutcome.SELECTED);
        verifyNoInteractions(metadataRepository);
        verify(repository, never()).insertBinding(any());
        verify(repository, never()).insertRevision(any());
        verify(repository, never()).insertAudit(any());
        verify(repository, never()).advanceHead(anyString(), anyString(), anyString(),
                org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyLong(),
                any(), any());
    }

    @Test
    void workspaceDefaultAbsentFallsBackToLegacyActiveWithExactProvenance() {
        when(repository.findBindingsByScope(TENANT, OntologyBindingScopeType.WORKSPACE_DEFAULT, TENANT))
                .thenReturn(List.of());
        when(metadataRepository.findActive(TENANT, "supply-chain")).thenReturn(Optional.of(
                new OntologyVersion(java.util.UUID.randomUUID(), TENANT, "v1", "Supply Chain",
                        null, "/graph", "ACTIVE", Instant.EPOCH, "legacy-release-1",
                        "d".repeat(64), "supply-chain")));

        OntologyBindingResolution result = resolver.resolve(
                new OntologyBindingResolutionRequest(null, null, null));

        assertThat(result.source()).isEqualTo(OntologyBindingResolutionSource.LEGACY_ACTIVE_DEFAULT);
        assertThat(result.bindingId()).isNull();
        assertThat(result.bindingRevision()).isNull();
        assertThat(result.projectReleaseId()).isNull();
        assertThat(result.projectReleaseDigest()).isNull();
        assertThat(result.ontologyId()).isEqualTo("supply-chain");
        assertThat(result.ontologyReleaseId()).isEqualTo("legacy-release-1");
        assertThat(result.ontologyReleaseDigest()).isEqualTo("d".repeat(64));
        assertThat(result.diagnostics()).extracting(OntologyBindingResolutionCandidate::outcome)
                .containsExactly(OntologyBindingResolutionCandidateOutcome.NOT_CONFIGURED,
                        OntologyBindingResolutionCandidateOutcome.NOT_CONFIGURED,
                        OntologyBindingResolutionCandidateOutcome.SELECTED);
        verify(metadataRepository).findActive(TENANT, "supply-chain");
    }

    @Test
    void revokedInvalidAmbiguousAndCorruptWorkspaceBindingsNeverFallThrough() {
        OntologyBinding activeHead = head(OntologyBindingState.ACTIVE, 1);
        OntologyBinding revokedHead = head(OntologyBindingState.REVOKED, 2);
        OntologyBindingRevision activeRevision = revision(1, OntologyBindingState.ACTIVE);
        OntologyBindingRevision revokedRevision = revision(2, OntologyBindingState.REVOKED);

        when(repository.findBindingsByScope(TENANT, OntologyBindingScopeType.WORKSPACE_DEFAULT, TENANT))
                .thenReturn(List.of(revokedHead));
        when(repository.findRevision(TENANT, revokedHead.bindingId(), 2))
                .thenReturn(Optional.of(revokedRevision));
        OntologyBindingResolutionException revoked = failureFor(
                new OntologyBindingResolutionRequest("supply-chain", null, null));
        assertThat(revoked.code()).isEqualTo("BINDING_REVOKED");
        assertThat(revoked.diagnostics().getLast().projectReleaseId()).isEqualTo("project-a");
        verifyNoInteractions(metadataRepository);

        mockReset();
        when(repository.findBindingsByScope(TENANT, OntologyBindingScopeType.WORKSPACE_DEFAULT, TENANT))
                .thenReturn(List.of(activeHead, head(OntologyBindingState.ACTIVE, 1)));
        OntologyBindingResolutionException ambiguous = failureFor(
                new OntologyBindingResolutionRequest("supply-chain", null, null));
        assertThat(ambiguous.code()).isEqualTo("BINDING_AMBIGUOUS");
        verifyNoInteractions(metadataRepository);

        mockReset();
        when(repository.findBindingsByScope(TENANT, OntologyBindingScopeType.WORKSPACE_DEFAULT, TENANT))
                .thenReturn(List.of(activeHead));
        when(repository.findRevision(TENANT, activeHead.bindingId(), 1))
                .thenReturn(Optional.of(activeRevision));
        when(projectReleaseService.resolveModule(TENANT, ACTOR, "project-a", "ontology-a"))
                .thenThrow(new ProjectNotFoundException("foreign"));
        OntologyBindingResolutionException missingTarget = failureFor(
                new OntologyBindingResolutionRequest("supply-chain", null, null));
        assertThat(missingTarget.code()).isEqualTo("BINDING_PROJECT_RELEASE_NOT_FOUND");
        OntologyBindingResolutionCandidate redacted = missingTarget.diagnostics().getLast();
        assertThat(redacted.visibility()).isEqualTo("REDACTED");
        assertThat(redacted.projectReleaseId()).isNull();
        assertThat(redacted.ontologyId()).isNull();
        verifyNoInteractions(metadataRepository);

        mockReset();
        when(repository.findBindingsByScope(TENANT, OntologyBindingScopeType.WORKSPACE_DEFAULT, TENANT))
                .thenReturn(List.of(activeHead));
        when(repository.findRevision(TENANT, activeHead.bindingId(), 1))
                .thenReturn(Optional.of(activeRevision));
        when(projectReleaseService.resolveModule(TENANT, ACTOR, "project-a", "ontology-a"))
                .thenReturn(new ProjectReleaseModule("project-a", PROJECT_DIGEST, "ontology-a",
                        "release:different", ONTOLOGY_DIGEST_A));
        OntologyBindingResolutionException mismatch = failureFor(
                new OntologyBindingResolutionRequest("supply-chain", null, null));
        assertThat(mismatch.code()).isEqualTo("BINDING_DIGEST_MISMATCH");
        verifyNoInteractions(metadataRepository);

        mockReset();
        when(repository.findBindingsByScope(TENANT, OntologyBindingScopeType.WORKSPACE_DEFAULT, TENANT))
                .thenReturn(List.of(activeHead));
        when(repository.findRevision(TENANT, activeHead.bindingId(), 1))
                .thenReturn(Optional.of(revision(1, OntologyBindingState.REVOKED)));
        OntologyBindingResolutionException corrupt = failureFor(
                new OntologyBindingResolutionRequest("supply-chain", null, null));
        assertThat(corrupt.code()).isEqualTo("BINDING_AMBIGUOUS");
        verifyNoInteractions(metadataRepository);
    }

    @Test
    void missingLegacyActiveFailsClosed() {
        when(repository.findBindingsByScope(TENANT, OntologyBindingScopeType.WORKSPACE_DEFAULT, TENANT))
                .thenReturn(List.of());
        when(metadataRepository.findActive(TENANT, "supply-chain")).thenReturn(Optional.empty());

        OntologyBindingResolutionException failure = failureFor(
                new OntologyBindingResolutionRequest(null, null, null));
        assertThat(failure.code()).isEqualTo("RESOURCE_NOT_FOUND");
        assertThat(failure.diagnostics()).extracting(OntologyBindingResolutionCandidate::outcome)
                .containsExactly(OntologyBindingResolutionCandidateOutcome.NOT_CONFIGURED,
                        OntologyBindingResolutionCandidateOutcome.NOT_CONFIGURED,
                        OntologyBindingResolutionCandidateOutcome.REJECTED);
    }

    private OntologyBindingResolutionException failureFor(OntologyBindingResolutionRequest request) {
        try {
            resolver.resolve(request);
            throw new AssertionError("expected resolution failure");
        } catch (OntologyBindingResolutionException failure) {
            return failure;
        }
    }

    private void assertResolutionFailure(
            OntologyBindingResolutionRequest request, String expectedCode) {
        try {
            resolver.resolve(request);
            throw new AssertionError("expected resolution failure " + expectedCode);
        } catch (OntologyBindingResolutionException failure) {
            assertThat(failure.code()).isEqualTo(expectedCode);
            assertThat(failure.contractVersion())
                    .isEqualTo(OntologyBindingResolver.CONTRACT_VERSION);
            assertThat(failure.diagnostics()).isNotEmpty();
        }
    }

    private void mockReset() {
        repository = mock(OntologyBindingRepository.class);
        projectReleaseService = mock(ProjectReleaseService.class);
        metadataRepository = mock(MetadataRepository.class);
        ProjectAuthorizationService authorization = mock(ProjectAuthorizationService.class);
        when(authorization.requireActor()).thenReturn(
                new ProjectAuthorizationService.Actor(TENANT, ACTOR));
        resolver = new OntologyBindingResolver(
                repository, projectReleaseService, metadataRepository, authorization);
    }

    private static OntologyBinding head(OntologyBindingState state, long revision) {
        return new OntologyBinding(TENANT, "binding-1", OntologyBindingScopeType.WORKSPACE_DEFAULT,
                TENANT, "actor:owner", revision, state, Instant.EPOCH, Instant.EPOCH);
    }

    private static OntologyBindingRevision revision(long revision, OntologyBindingState state) {
        return new OntologyBindingRevision(
                TENANT, "binding-1", revision, OntologyBindingScopeType.WORKSPACE_DEFAULT,
                TENANT, state, "project-a", PROJECT_DIGEST, "ontology-a", RELEASE_A,
                ONTOLOGY_DIGEST_A, null, "actor:owner", "actor:owner", "history", Instant.EPOCH);
    }

    private static ProjectReleaseModule module(String projectId, String ontologyId) {
        return new ProjectReleaseModule(projectId, PROJECT_DIGEST, ontologyId,
                projectId.equals("project-b") ? RELEASE_B : RELEASE_A,
                projectId.equals("project-b") ? ONTOLOGY_DIGEST_B : ONTOLOGY_DIGEST_A);
    }
}
