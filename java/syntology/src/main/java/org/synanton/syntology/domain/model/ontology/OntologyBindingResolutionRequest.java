package org.synanton.syntology.domain.model.ontology;

/** Inputs to deterministic binding resolution; every source is optional by design. */
public record OntologyBindingResolutionRequest(
        String legacyDefaultOntologyId,
        OntologyBindingSelection perRunSelection,
        OntologyBindingSelection legacyProcessSelection
) {
}
