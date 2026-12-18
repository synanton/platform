package org.synanton.syntology.domain.model.ontology;

import java.util.List;

/** Immutable draft content snapshot captured when a validation run is submitted. */
public record OntologyDraftSnapshot(
        String ontologyId,
        long draftRevision,
        String name,
        String description,
        List<String> namespaces,
        List<OntologyDraftClass> classes,
        List<OntologyDraftProperty> properties
) {
    public OntologyDraftSnapshot {
        description = description == null ? "" : description;
        namespaces = namespaces == null ? List.of() : List.copyOf(namespaces);
        classes = classes == null ? List.of() : List.copyOf(classes);
        properties = properties == null ? List.of() : List.copyOf(properties);
    }
}
