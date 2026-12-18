package org.synanton.syntology.domain.model.ontology;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Tenant/owner-scoped mutable ontology draft; published releases stay in OntologyVersion. */
public record OntologyDraft(
        String tenantId,
        String ontologyId,
        String ownerActorId,
        long revision,
        String name,
        String description,
        List<String> namespaces,
        List<OntologyDraftClass> classes,
        List<OntologyDraftProperty> properties,
        String createdBy,
        String updatedBy,
        Instant createdAt,
        Instant updatedAt
) {
    public OntologyDraft {
        namespaces = namespaces == null
                ? List.of() : Collections.unmodifiableList(new ArrayList<>(namespaces));
        classes = classes == null
                ? List.of() : Collections.unmodifiableList(new ArrayList<>(classes));
        properties = properties == null
                ? List.of() : Collections.unmodifiableList(new ArrayList<>(properties));
        description = description == null ? "" : description;
    }
}
