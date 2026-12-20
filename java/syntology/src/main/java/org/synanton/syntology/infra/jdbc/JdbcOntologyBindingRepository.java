package org.synanton.syntology.infra.jdbc;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.synanton.syntology.domain.model.ontology.OntologyBinding;
import org.synanton.syntology.domain.model.ontology.OntologyBindingAuditEvent;
import org.synanton.syntology.domain.model.ontology.OntologyBindingOperation;
import org.synanton.syntology.domain.model.ontology.OntologyBindingRevision;
import org.synanton.syntology.domain.model.ontology.OntologyBindingScopeType;
import org.synanton.syntology.domain.model.ontology.OntologyBindingState;
import org.synanton.syntology.domain.port.out.OntologyBindingRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

@Repository
public class JdbcOntologyBindingRepository implements OntologyBindingRepository {
    private static final RowMapper<OntologyBinding> BINDING_MAPPER = (rs, rowNum) ->
            new OntologyBinding(
                    rs.getString("tenant_id"),
                    rs.getString("binding_id"),
                    OntologyBindingScopeType.valueOf(rs.getString("scope_type")),
                    rs.getString("scope_key"),
                    rs.getString("owner_actor_id"),
                    rs.getLong("current_revision"),
                    OntologyBindingState.valueOf(rs.getString("state")),
                    rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant());

    private static final RowMapper<OntologyBindingRevision> REVISION_MAPPER = (rs, rowNum) ->
            new OntologyBindingRevision(
                    rs.getString("tenant_id"),
                    rs.getString("binding_id"),
                    rs.getLong("revision"),
                    OntologyBindingScopeType.valueOf(rs.getString("scope_type")),
                    rs.getString("scope_key"),
                    OntologyBindingState.valueOf(rs.getString("state")),
                    rs.getString("project_release_id"),
                    rs.getString("project_release_digest"),
                    rs.getString("ontology_id"),
                    rs.getString("ontology_release_id"),
                    rs.getString("ontology_release_digest"),
                    rs.getString("profile_id"),
                    rs.getString("owner_actor_id"),
                    rs.getString("changed_by"),
                    rs.getString("change_reason"),
                    rs.getTimestamp("created_at").toInstant());

    private static final RowMapper<OntologyBindingAuditEvent> AUDIT_MAPPER = (rs, rowNum) ->
            new OntologyBindingAuditEvent(
                    rs.getString("tenant_id"),
                    rs.getString("event_id"),
                    rs.getString("binding_id"),
                    rs.getLong("revision"),
                    OntologyBindingOperation.valueOf(rs.getString("operation")),
                    rs.getString("actor_id"),
                    nullableLong(rs, "previous_revision"),
                    nullableState(rs.getString("previous_state")),
                    OntologyBindingState.valueOf(rs.getString("new_state")),
                    rs.getString("outcome"),
                    rs.getString("project_release_id"),
                    rs.getString("project_release_digest"),
                    rs.getString("ontology_id"),
                    rs.getString("ontology_release_id"),
                    rs.getString("ontology_release_digest"),
                    rs.getString("change_reason"),
                    rs.getTimestamp("occurred_at").toInstant());

    private final JdbcTemplate jdbcTemplate;

    public JdbcOntologyBindingRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<OntologyBinding> findBinding(String tenantId, String bindingId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_bindings WHERE tenant_id = ? AND binding_id = ?",
                BINDING_MAPPER, tenantId, bindingId).stream().findFirst();
    }

    @Override
    public Optional<OntologyBinding> findBindingForUpdate(String tenantId, String bindingId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_bindings WHERE tenant_id = ? AND binding_id = ? FOR UPDATE",
                BINDING_MAPPER, tenantId, bindingId).stream().findFirst();
    }

    @Override
    public Optional<OntologyBinding> findBindingByScope(
            String tenantId, OntologyBindingScopeType scopeType, String scopeKey) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_bindings "
                        + "WHERE tenant_id = ? AND scope_type = ? AND scope_key = ?",
                BINDING_MAPPER, tenantId, scopeType.name(), scopeKey).stream().findFirst();
    }

    @Override
    public List<OntologyBinding> findBindingsByScope(
            String tenantId, OntologyBindingScopeType scopeType, String scopeKey) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_bindings "
                        + "WHERE tenant_id = ? AND scope_type = ? AND scope_key = ? "
                        + "ORDER BY binding_id",
                BINDING_MAPPER, tenantId, scopeType.name(), scopeKey);
    }

    @Override
    public Optional<OntologyBinding> findBindingByScopeForUpdate(
            String tenantId, OntologyBindingScopeType scopeType, String scopeKey) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_bindings "
                        + "WHERE tenant_id = ? AND scope_type = ? AND scope_key = ? FOR UPDATE",
                BINDING_MAPPER, tenantId, scopeType.name(), scopeKey).stream().findFirst();
    }

    @Override
    public List<OntologyBinding> listBindings(String tenantId, String ownerActorId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_bindings "
                        + "WHERE tenant_id = ? AND owner_actor_id = ? "
                        + "ORDER BY scope_type, scope_key, binding_id",
                BINDING_MAPPER, tenantId, ownerActorId);
    }

    @Override
    public boolean insertBinding(OntologyBinding binding) {
        return jdbcTemplate.update(
                "INSERT INTO syntology.ontology_bindings (tenant_id, binding_id, scope_type, scope_key, "
                        + "owner_actor_id, current_revision, state, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
                binding.tenantId(), binding.bindingId(), binding.scopeType().name(),
                binding.scopeKey(), binding.ownerActorId(), binding.currentRevision(),
                binding.state().name(), Timestamp.from(binding.createdAt()),
                Timestamp.from(binding.updatedAt())) == 1;
    }

    @Override
    public boolean advanceHead(
            String tenantId,
            String bindingId,
            String ownerActorId,
            long expectedRevision,
            long nextRevision,
            OntologyBindingState nextState,
            java.time.Instant updatedAt
    ) {
        return jdbcTemplate.update(
                "UPDATE syntology.ontology_bindings SET current_revision = ?, state = ?, updated_at = ? "
                        + "WHERE tenant_id = ? AND binding_id = ? AND owner_actor_id = ? "
                        + "AND current_revision = ?",
                nextRevision, nextState.name(), Timestamp.from(updatedAt), tenantId, bindingId,
                ownerActorId, expectedRevision) == 1;
    }

    @Override
    public boolean insertRevision(OntologyBindingRevision revision) {
        return jdbcTemplate.update(
                "INSERT INTO syntology.ontology_binding_revisions (tenant_id, binding_id, revision, "
                        + "scope_type, scope_key, state, project_release_id, project_release_digest, "
                        + "ontology_id, ontology_release_id, ontology_release_digest, profile_id, "
                        + "owner_actor_id, changed_by, change_reason, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT DO NOTHING",
                revision.tenantId(), revision.bindingId(), revision.revision(),
                revision.scopeType().name(), revision.scopeKey(), revision.state().name(),
                revision.projectReleaseId(), revision.projectReleaseDigest(),
                revision.ontologyId(), revision.ontologyReleaseId(),
                revision.ontologyReleaseDigest(), revision.profileId(), revision.ownerActorId(),
                revision.changedBy(), revision.changeReason(), Timestamp.from(revision.createdAt())) == 1;
    }

    @Override
    public Optional<OntologyBindingRevision> findRevision(String tenantId, String bindingId, long revision) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_binding_revisions "
                        + "WHERE tenant_id = ? AND binding_id = ? AND revision = ?",
                REVISION_MAPPER, tenantId, bindingId, revision).stream().findFirst();
    }

    @Override
    public List<OntologyBindingRevision> listRevisions(String tenantId, String bindingId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_binding_revisions "
                        + "WHERE tenant_id = ? AND binding_id = ? ORDER BY revision DESC",
                REVISION_MAPPER, tenantId, bindingId);
    }

    @Override
    public boolean insertAudit(OntologyBindingAuditEvent event) {
        return jdbcTemplate.update(
                "INSERT INTO syntology.ontology_binding_audit (tenant_id, event_id, binding_id, "
                        + "revision, operation, actor_id, previous_revision, previous_state, new_state, "
                        + "outcome, project_release_id, project_release_digest, ontology_id, "
                        + "ontology_release_id, ontology_release_digest, change_reason, occurred_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT DO NOTHING",
                event.tenantId(), event.eventId(), event.bindingId(), event.revision(),
                event.operation().name(), event.actorId(), event.previousRevision(),
                event.previousState() == null ? null : event.previousState().name(),
                event.newState().name(), event.outcome(), event.projectReleaseId(),
                event.projectReleaseDigest(), event.ontologyId(), event.ontologyReleaseId(),
                event.ontologyReleaseDigest(), event.changeReason(),
                Timestamp.from(event.occurredAt())) == 1;
    }

    @Override
    public Optional<OntologyBindingAuditEvent> findAudit(String tenantId, String bindingId, long revision) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_binding_audit "
                        + "WHERE tenant_id = ? AND binding_id = ? AND revision = ?",
                AUDIT_MAPPER, tenantId, bindingId, revision).stream().findFirst();
    }

    @Override
    public List<OntologyBindingAuditEvent> listAudit(String tenantId, String bindingId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_binding_audit "
                        + "WHERE tenant_id = ? AND binding_id = ? ORDER BY revision",
                AUDIT_MAPPER, tenantId, bindingId);
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static OntologyBindingState nullableState(String value) {
        return value == null ? null : OntologyBindingState.valueOf(value);
    }
}
