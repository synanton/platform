package org.synanton.syntology.domain.model.ontology;

/** Result of importing an artifact into a mutable draft; releases remain untouched. */
public record OntologyImportResult(
        String format,
        String sourceSha256,
        OntologyDraft draft
) {
}
