package org.synanton.syntology.domain.model.ontology;

import java.util.List;

/** Parsed import payload before draft identity/owner/metadata fallback is applied. */
public record ParsedOntologyImport(
        String name,
        String description,
        List<String> namespaces,
        List<OntologyDraftClass> classes,
        List<OntologyDraftProperty> properties
) {
    public ParsedOntologyImport {
        namespaces = namespaces == null ? List.of() : List.copyOf(namespaces);
        classes = classes == null ? List.of() : List.copyOf(classes);
        properties = properties == null ? List.of() : List.copyOf(properties);
    }
}
