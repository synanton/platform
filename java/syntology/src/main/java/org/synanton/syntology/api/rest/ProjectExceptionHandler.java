package org.synanton.syntology.api.rest;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.synanton.syntology.domain.service.ProjectAuthenticationException;
import org.synanton.syntology.domain.service.ProjectConflictException;
import org.synanton.syntology.domain.service.ProjectNotFoundException;
import org.synanton.syntology.domain.service.ProjectValidationException;

import java.util.Map;
import java.util.UUID;

/** Canonical RFC 9457 problem responses for authoritative project operations. */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = ProjectController.class)
public class ProjectExceptionHandler {

    @ExceptionHandler(ProjectValidationException.class)
    ResponseEntity<ApiProblem> validation(ProjectValidationException ex, HttpServletRequest request) {
        return problem(400, "VALIDATION_ERROR", "Validation Failed", ex.getMessage(), request,
                Map.of("diagnostics", ex.diagnostics()), false);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ApiProblem> badRequest(IllegalArgumentException ex, HttpServletRequest request) {
        return problem(400, "VALIDATION_ERROR", "Validation Failed", ex.getMessage(), request, Map.of(), false);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ApiProblem> malformedWebInput(Exception ex, HttpServletRequest request) {
        return problem(400, "VALIDATION_ERROR", "Validation Failed", "Malformed request input", request,
                Map.of(), false);
    }

    @ExceptionHandler(ProjectConflictException.class)
    ResponseEntity<ApiProblem> conflict(ProjectConflictException ex, HttpServletRequest request) {
        return problem(409, "RESOURCE_CONFLICT", "Resource Conflict", ex.getMessage(), request, Map.of(), false);
    }

    @ExceptionHandler(ProjectAuthenticationException.class)
    ResponseEntity<ApiProblem> authentication(ProjectAuthenticationException ex, HttpServletRequest request) {
        return problem(401, "AUTHENTICATION_REQUIRED", "Authentication Required", ex.getMessage(), request,
                Map.of(), false);
    }

    @ExceptionHandler(ProjectNotFoundException.class)
    ResponseEntity<ApiProblem> notFound(ProjectNotFoundException ex, HttpServletRequest request) {
        return problem(404, "RESOURCE_NOT_FOUND", "Resource Not Found", ex.getMessage(), request, Map.of(), false);
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ApiProblem> unavailable(DataAccessException ex, HttpServletRequest request) {
        return problem(503, "DEPENDENCY_UNAVAILABLE", "Dependency Unavailable",
                "Authoritative project persistence is unavailable", request, Map.of(), true);
    }

    private ResponseEntity<ApiProblem> problem(
            int status,
            String code,
            String title,
            String detail,
            HttpServletRequest request,
            Map<String, Object> details,
            boolean retryable
    ) {
        ApiProblem body = new ApiProblem(
                "about:blank", title, status, detail, request.getRequestURI(), code, retryable,
                UUID.randomUUID().toString(), details);
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body);
    }

    public record ApiProblem(
            String type,
            String title,
            int status,
            String detail,
            String instance,
            String code,
            boolean retryable,
            String request_id,
            Map<String, Object> details
    ) {
    }
}
