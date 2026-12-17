package org.synanton.syntology.domain.model.project;

import org.jspecify.annotations.Nullable;

import java.util.Comparator;
import java.util.List;

/** Result of deterministic manifest-v1 validation, not a project-release eligibility decision. */
public record ProjectManifestValidationResult(
        boolean valid,
        @Nullable String computedDigest,
        List<Diagnostic> diagnostics
) {
    public ProjectManifestValidationResult {
        diagnostics = diagnostics.stream()
                .sorted(Comparator.comparing(Diagnostic::path)
                        .thenComparing(Diagnostic::code)
                        .thenComparing(Diagnostic::message)
                        .thenComparing(Diagnostic::remediation))
                .toList();
    }

    public record Diagnostic(
            String code,
            Severity severity,
            String path,
            @Nullable String artifactId,
            String message,
            String remediation
    ) {
        public static Diagnostic error(
                String code,
                String path,
                @Nullable String artifactId,
                String message,
                String remediation
        ) {
            return new Diagnostic(code, Severity.ERROR, path, artifactId, message, remediation);
        }
    }

    public enum Severity {
        ERROR
    }
}
