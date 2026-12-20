package org.synanton.syntology.domain.port.out;

import org.synanton.syntology.domain.model.ontology.OntologyBinding;
import org.synanton.syntology.domain.model.ontology.OntologyBindingAuditEvent;
import org.synanton.syntology.domain.model.ontology.OntologyBindingRevision;
import org.synanton.syntology.domain.model.ontology.OntologyBindingScopeType;
import org.synanton.syntology.domain.model.ontology.OntologyBindingState;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Tenant-scoped persistence for ontology binding heads, immutable revisions, and audit events. */
public interface OntologyBindingRepository {

    Optional<OntologyBinding> findBinding(String tenantId, String bindingId);

    Optional<OntologyBinding> findBindingForUpdate(String tenantId, String bindingId);

    Optional<OntologyBinding> findBindingByScope(
            String tenantId, OntologyBindingScopeType scopeType, String scopeKey);

    List<OntologyBinding> findBindingsByScope(
            String tenantId, OntologyBindingScopeType scopeType, String scopeKey);

    Optional<OntologyBinding> findBindingByScopeForUpdate(
            String tenantId, OntologyBindingScopeType scopeType, String scopeKey);

    List<OntologyBinding> listBindings(String tenantId, String ownerActorId);

    boolean insertBinding(OntologyBinding binding);

    boolean advanceHead(String tenantId, String bindingId, String ownerActorId,
                        long expectedRevision, long nextRevision,
                        OntologyBindingState nextState, Instant updatedAt);

    boolean insertRevision(OntologyBindingRevision revision);

    Optional<OntologyBindingRevision> findRevision(String tenantId, String bindingId, long revision);

    List<OntologyBindingRevision> listRevisions(String tenantId, String bindingId);

    boolean insertAudit(OntologyBindingAuditEvent event);

    Optional<OntologyBindingAuditEvent> findAudit(String tenantId, String bindingId, long revision);

    List<OntologyBindingAuditEvent> listAudit(String tenantId, String bindingId);
}
