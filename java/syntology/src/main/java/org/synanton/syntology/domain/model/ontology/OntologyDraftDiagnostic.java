package org.synanton.syntology.domain.model.ontology;

import org.jspecify.annotations.Nullable;

import java.util.Comparator;
import java.util.List;

/** Actionable structured ontology-draft validation diagnostic. */
public record OntologyDraftDiagnostic(
        String code,
        String path,
        @Nullable String term,
        String message,
        String remediation
) {
    public static List<OntologyDraftDiagnostic> sorted(List<OntologyDraftDiagnostic> diagnostics) {
        return diagnostics.stream()
                .sorted(Comparator.comparing(OntologyDraftDiagnostic::path)
                        .thenComparing(OntologyDraftDiagnostic::code)
                        .thenComparing(diagnostic -> diagnostic.term() == null ? "" : diagnostic.term())
                        .thenComparing(OntologyDraftDiagnostic::message)
                        .thenComparing(OntologyDraftDiagnostic::remediation))
                .toList();
    }
}
