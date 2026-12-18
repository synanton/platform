package org.synanton.syntology.domain.model.ontology;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Validated property entry in a mutable ontology draft. */
public record OntologyDraftProperty(
        String uri,
        String label,
        List<String> aliases,
        String domain,
        String range,
        Map<String, String> annotations,
        List<OntologyDraftConstraint> constraints
) {
    public OntologyDraftProperty {
        aliases = aliases == null
                ? List.of() : Collections.unmodifiableList(new ArrayList<>(aliases));
        annotations = annotations == null
                ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(annotations));
        constraints = constraints == null
                ? List.of() : Collections.unmodifiableList(new ArrayList<>(constraints));
    }
}
