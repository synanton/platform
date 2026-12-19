package org.synanton.syntology.api.rest;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.synanton.syntology.domain.service.OntologyAuthoringConflictException;
import org.synanton.syntology.domain.service.OntologyDraftNotFoundException;
import org.synanton.syntology.domain.service.OntologyDraftValidationException;
import org.synanton.syntology.domain.service.OntologyDraftValidationRunNotFoundException;
import org.synanton.syntology.domain.service.OntologyImportException;
import org.synanton.syntology.domain.service.OntologyImportFormatException;
import org.synanton.syntology.domain.service.OntologyPublicationException;
import org.synanton.syntology.domain.service.ProjectAuthenticationException;

import java.util.Map;
import java.util.UUID;

/** Canonical RFC 9457 responses for ontology catalog/draft authoring. */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = {
        OntologyCatalogController.class,
        OntologyDraftValidationController.class
})
public class OntologyAuthoringExceptionHandler {

    @ExceptionHandler(OntologyDraftValidationException.class)
    ResponseEntity<ProjectExceptionHandler.ApiProblem> validation(
            OntologyDraftValidationException ex, HttpServletRequest request) {
        return problem(400, "ONTOLOGY_DRAFT_INVALID", "Ontology Draft Invalid",
                ex.getMessage(), request, Map.of("diagnostics", ex.diagnostics()), false);
    }

    @ExceptionHandler(OntologyImportException.class)
    ResponseEntity<ProjectExceptionHandler.ApiProblem> importInvalid(
            OntologyImportException ex, HttpServletRequest request) {
        return problem(400, "ONTOLOGY_IMPORT_INVALID", "Ontology Import Invalid",
                ex.getMessage(), request, Map.of("diagnostics", ex.diagnostics()), false);
    }

    @ExceptionHandler(OntologyImportFormatException.class)
    ResponseEntity<ProjectExceptionHandler.ApiProblem> unsupportedFormat(
            OntologyImportFormatException ex, HttpServletRequest request) {
        return problem(415, "UNSUPPORTED_IMPORT_FORMAT", "Unsupported Import Format",
                ex.getMessage(), request,
                Map.of("requestedFormat", ex.requestedFormat() == null ? "" : ex.requestedFormat(),
                        "supportedFormats", ex.supportedFormats()),
                false);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ProjectExceptionHandler.ApiProblem> uploadTooLarge(
            MaxUploadSizeExceededException ex, HttpServletRequest request) {
        return problem(400, "ONTOLOGY_IMPORT_INVALID", "Ontology Import Invalid",
                "Ontology import exceeds the upload limit", request,
                Map.of("diagnostics", java.util.List.of(
                        new org.synanton.syntology.domain.model.ontology.OntologyDraftDiagnostic(
                                "import_too_large", "/file", null,
                                "Upload exceeds the configured multipart limit",
                                "Reduce the artifact size or split the ontology into modules."))),
                false);
    }

    @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class})
    ResponseEntity<ProjectExceptionHandler.ApiProblem> badRequest(
            Exception ex, HttpServletRequest request) {
        return problem(400, "VALIDATION_ERROR", "Validation Failed",
                ex instanceof IllegalArgumentException ? ex.getMessage() : "Malformed request input",
                request, Map.of(), false);
    }

    @ExceptionHandler(ProjectAuthenticationException.class)
    ResponseEntity<Map<String, Object>> authentication(ProjectAuthenticationException ex) {
        return ResponseEntity.status(401).contentType(MediaType.APPLICATION_JSON).body(Map.of(
                "status", 401,
                "code", "AUTHENTICATION_REQUIRED",
                "detail", ex.getMessage(),
                "retryable", false,
                "request_id", UUID.randomUUID().toString()));
    }

    @ExceptionHandler(OntologyDraftNotFoundException.class)
    ResponseEntity<ProjectExceptionHandler.ApiProblem> notFound(
            OntologyDraftNotFoundException ex, HttpServletRequest request) {
        return problem(404, "RESOURCE_NOT_FOUND", "Resource Not Found",
                ex.getMessage(), request, Map.of(), false);
    }

    @ExceptionHandler(OntologyDraftValidationRunNotFoundException.class)
    ResponseEntity<ProjectExceptionHandler.ApiProblem> validationRunNotFound(
            OntologyDraftValidationRunNotFoundException ex, HttpServletRequest request) {
        return problem(404, "RESOURCE_NOT_FOUND", "Resource Not Found",
                ex.getMessage(), request, Map.of(), false);
    }

    @ExceptionHandler(OntologyPublicationException.class)
    ResponseEntity<ProjectExceptionHandler.ApiProblem> publication(
            OntologyPublicationException ex, HttpServletRequest request) {
        String title = ex.status() == 404 ? "Resource Not Found"
                : ex.status() == 415 ? "Unsupported Export Format"
                : ex.status() == 503 ? "Ontology Publication Unavailable"
                : "Ontology Publication Rejected";
        return problem(ex.status(), ex.code(), title, ex.getMessage(), request, Map.of(),
                ex.status() == 503);
    }

    @ExceptionHandler(OntologyAuthoringConflictException.class)
    ResponseEntity<ProjectExceptionHandler.ApiProblem> conflict(
            OntologyAuthoringConflictException ex, HttpServletRequest request) {
        return problem(409, "RESOURCE_CONFLICT", "Resource Conflict",
                ex.getMessage(), request, Map.of(), false);
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ProjectExceptionHandler.ApiProblem> unavailable(
            DataAccessException ex, HttpServletRequest request) {
        return problem(503, "DEPENDENCY_UNAVAILABLE", "Dependency Unavailable",
                "Ontology authoring persistence is unavailable", request, Map.of(), true);
    }

    private static ResponseEntity<ProjectExceptionHandler.ApiProblem> problem(
            int status,
            String code,
            String title,
            String detail,
            HttpServletRequest request,
            Map<String, Object> details,
            boolean retryable
    ) {
        ProjectExceptionHandler.ApiProblem body = new ProjectExceptionHandler.ApiProblem(
                "about:blank", title, status, detail, request.getRequestURI(), code, retryable,
                UUID.randomUUID().toString(), details);
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body);
    }
}
