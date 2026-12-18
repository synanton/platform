package org.synanton.syntology.domain.model.ontology;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Validated class entry in a mutable ontology draft. */
public record OntologyDraftClass(
        String uri,
        String label,
        List<String> aliases,
        List<String> superTypes,
        Map<String, String> annotations
) {
    public OntologyDraftClass {
        aliases = aliases == null
                ? List.of() : Collections.unmodifiableList(new ArrayList<>(aliases));
        superTypes = superTypes == null
                ? List.of() : Collections.unmodifiableList(new ArrayList<>(superTypes));
        annotations = annotations == null
                ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(annotations));
    }
}
