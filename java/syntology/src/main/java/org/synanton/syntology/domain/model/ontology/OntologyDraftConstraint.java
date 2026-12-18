package org.synanton.syntology.domain.model.ontology;

/** One supported draft constraint; unsupported types fail validation. */
public record OntologyDraftConstraint(String type, String value) {
}
