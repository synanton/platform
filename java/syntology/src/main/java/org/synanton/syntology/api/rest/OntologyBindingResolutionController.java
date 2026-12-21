package org.synanton.syntology.api.rest;

import com.fasterxml.jackson.annotation.JsonAlias;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.synanton.syntology.domain.model.ontology.OntologyBindingResolution;
import org.synanton.syntology.domain.model.ontology.OntologyBindingResolutionCandidate;
import org.synanton.syntology.domain.model.ontology.OntologyBindingResolutionException;
import org.synanton.syntology.domain.model.ontology.OntologyBindingResolutionRequest;
import org.synanton.syntology.domain.model.ontology.OntologyBindingSelection;
import org.synanton.syntology.domain.service.OntologyBindingResolver;
import org.synanton.syntology.domain.service.ProjectAuthenticationException;

import java.util.List;

/** Internal deterministic ontology binding resolution for processing runs. */
@RestController
@RequestMapping("/api/v1/ontology-bindings")
public class OntologyBindingResolutionController {

    private final OntologyBindingResolver resolver;

    public OntologyBindingResolutionController(OntologyBindingResolver resolver) {
        this.resolver = resolver;
    }

    @PostMapping("/resolve")
    public ResponseEntity<BindingResolutionResponse> resolve(
            @RequestBody(required = false) ResolutionRequest request
    ) {
        OntologyBindingResolution resolution = resolver.resolve(new OntologyBindingResolutionRequest(
                request == null ? null : request.legacyDefaultOntologyId(),
                request == null ? null : selection(request.perRunSelection()),
                request == null ? null : selection(request.legacyProcessSelection())));
        return ResponseEntity.ok(response(resolution));
    }

    private static OntologyBindingSelection selection(SelectionRequest selection) {
        if (selection == null) {
            return null;
        }
        return new OntologyBindingSelection(
                selection.projectReleaseId(), selection.projectReleaseDigest(),
                selection.ontologyId(), selection.ontologyReleaseId(),
                selection.ontologyReleaseDigest());
    }

    private static BindingResolutionResponse response(OntologyBindingResolution resolution) {
        return new BindingResolutionResponse(
                resolution.source().name(),
                resolution.scopeType() == null ? null : resolution.scopeType().name(),
                resolution.scopeKey(),
                resolution.bindingId(),
                resolution.bindingRevision(),
                resolution.projectReleaseId(),
                resolution.projectReleaseDigest(),
                resolution.ontologyId(),
                resolution.ontologyReleaseId(),
                resolution.ontologyReleaseDigest(),
                resolution.contractVersion(),
                candidates(resolution.diagnostics()));
    }

    private static List<BindingResolutionCandidateResponse> candidates(
            List<OntologyBindingResolutionCandidate> diagnostics
    ) {
        return diagnostics.stream().map(candidate -> new BindingResolutionCandidateResponse(
                candidate.slot(), candidate.source() == null ? null : candidate.source().name(),
                candidate.outcome() == null ? null : candidate.outcome().name(),
                candidate.visibility(), candidate.code(), candidate.message(),
                candidate.scopeType() == null ? null : candidate.scopeType().name(),
                candidate.scopeKey(), candidate.bindingId(), candidate.bindingRevision(),
                candidate.projectReleaseId(), candidate.projectReleaseDigest(),
                candidate.ontologyId(), candidate.ontologyReleaseId(),
                candidate.ontologyReleaseDigest())).toList();
    }

    @ExceptionHandler(OntologyBindingResolutionException.class)
    ResponseEntity<BindingResolutionErrorResponse> resolutionFailure(
            OntologyBindingResolutionException failure
    ) {
        return ResponseEntity.status(statusFor(failure.code()))
                .body(new BindingResolutionErrorResponse(
                        failure.code(), failure.getMessage(), failure.contractVersion(),
                        candidates(failure.diagnostics())));
    }

    @ExceptionHandler(ProjectAuthenticationException.class)
    ResponseEntity<BindingResolutionErrorResponse> authenticationFailure(
            ProjectAuthenticationException failure
    ) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new BindingResolutionErrorResponse(
                        "AUTHENTICATION_REQUIRED", failure.getMessage(),
                        OntologyBindingResolver.CONTRACT_VERSION, List.of()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<BindingResolutionErrorResponse> malformedRequest(HttpMessageNotReadableException failure) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new BindingResolutionErrorResponse(
                        "BINDING_TARGET_INVALID", "Malformed binding resolution request",
                        OntologyBindingResolver.CONTRACT_VERSION, List.of()));
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<BindingResolutionErrorResponse> persistenceUnavailable(DataAccessException failure) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new BindingResolutionErrorResponse(
                        "DEPENDENCY_UNAVAILABLE", "Authoritative binding persistence is unavailable",
                        OntologyBindingResolver.CONTRACT_VERSION, List.of()));
    }

    private static HttpStatus statusFor(String code) {
        return switch (code) {
            case "BINDING_SCOPE_INVALID", "BINDING_SCOPE_UNSUPPORTED", "BINDING_TARGET_INVALID" ->
                    HttpStatus.BAD_REQUEST;
            case "BINDING_PROJECT_RELEASE_NOT_FOUND", "BINDING_ONTOLOGY_MODULE_NOT_FOUND",
                    "RESOURCE_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "BINDING_DIGEST_MISMATCH", "BINDING_AMBIGUOUS", "BINDING_REVOKED",
                    "BINDING_NOT_ACTIVE", "BINDING_CONFLICT" -> HttpStatus.CONFLICT;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
    }

    public record ResolutionRequest(
            @JsonAlias("legacy_default_ontology_id") String legacyDefaultOntologyId,
            @JsonAlias("per_run_selection") SelectionRequest perRunSelection,
            @JsonAlias("legacy_process_selection") SelectionRequest legacyProcessSelection
    ) {
    }

    public record SelectionRequest(
            @JsonAlias("project_release_id") String projectReleaseId,
            @JsonAlias("project_release_digest") String projectReleaseDigest,
            @JsonAlias("ontology_id") String ontologyId,
            @JsonAlias("ontology_release_id") String ontologyReleaseId,
            @JsonAlias("ontology_release_digest") String ontologyReleaseDigest
    ) {
    }

    public record BindingResolutionResponse(
            String bindingSource,
            String scopeType,
            String scopeKey,
            String bindingId,
            Long bindingRevision,
            String projectReleaseId,
            String projectReleaseDigest,
            String ontologyId,
            String ontologyReleaseId,
            String ontologyReleaseDigest,
            String contractVersion,
            List<BindingResolutionCandidateResponse> diagnostics
    ) {
    }

    public record BindingResolutionCandidateResponse(
            String slot,
            String source,
            String outcome,
            String visibility,
            String code,
            String message,
            String scopeType,
            String scopeKey,
            String bindingId,
            Long bindingRevision,
            String projectReleaseId,
            String projectReleaseDigest,
            String ontologyId,
            String ontologyReleaseId,
            String ontologyReleaseDigest
    ) {
    }

    public record BindingResolutionErrorResponse(
            String code,
            String message,
            String contractVersion,
            List<BindingResolutionCandidateResponse> diagnostics
    ) {
    }
}
