package org.synanton.syntology.domain.port.out;

import org.synanton.syntology.domain.model.ontology.OntologyDraftPublication;

import java.util.Optional;

/** Persistence port for immutable draft-derived ontology release publications. */
public interface OntologyDraftPublicationRepository {

    Optional<OntologyDraftPublication> findByReleaseId(String tenantId, String releaseId);

    Optional<OntologyDraftPublication> findByVersion(String tenantId, String version);

    boolean insert(OntologyDraftPublication publication);
}
