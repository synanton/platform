package org.synanton.syntology.domain.port.out;

import org.synanton.syntology.domain.model.ontology.OntologyDraft;

import java.util.List;
import java.util.Optional;

/** Persistence port for mutable ontology drafts; immutable releases remain in MetadataRepository. */
public interface OntologyDraftRepository {

    Optional<OntologyDraft> findDraft(String tenantId, String ontologyId);

    Optional<OntologyDraft> findDraftForUpdate(String tenantId, String ontologyId);

    List<OntologyDraft> listDrafts(String tenantId, String ownerActorId);

    boolean insertDraft(OntologyDraft draft);

    boolean updateDraft(String tenantId, String ontologyId, String ownerActorId,
                        long expectedRevision, OntologyDraft updated);
}
