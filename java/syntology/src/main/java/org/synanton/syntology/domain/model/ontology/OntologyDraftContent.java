package org.synanton.syntology.domain.model.ontology;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Editable content of an ontology draft, independent of identity/revision metadata. */
public record OntologyDraftContent(
        String name,
        String description,
        List<String> namespaces,
        List<OntologyDraftClass> classes,
        List<OntologyDraftProperty> properties
) {
    public OntologyDraftContent {
        namespaces = namespaces == null
                ? List.of() : Collections.unmodifiableList(new ArrayList<>(namespaces));
        classes = classes == null
                ? List.of() : Collections.unmodifiableList(new ArrayList<>(classes));
        properties = properties == null
                ? List.of() : Collections.unmodifiableList(new ArrayList<>(properties));
        description = description == null ? "" : description;
    }
}
