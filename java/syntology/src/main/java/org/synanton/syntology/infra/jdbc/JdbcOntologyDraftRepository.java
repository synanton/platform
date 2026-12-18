package org.synanton.syntology.infra.jdbc;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.synanton.syntology.domain.model.ontology.OntologyDraft;
import org.synanton.syntology.domain.model.ontology.OntologyDraftClass;
import org.synanton.syntology.domain.model.ontology.OntologyDraftProperty;
import org.synanton.syntology.domain.port.out.OntologyDraftRepository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

@Repository
public class JdbcOntologyDraftRepository implements OntologyDraftRepository {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final RowMapper<OntologyDraft> DRAFT_MAPPER = (rs, rowNum) -> {
        try {
            DraftDocument document = MAPPER.readValue(rs.getString("document_json"), DraftDocument.class);
            return new OntologyDraft(
                    rs.getString("tenant_id"),
                    rs.getString("ontology_id"),
                    rs.getString("owner_actor_id"),
                    rs.getLong("revision"),
                    rs.getString("name"),
                    rs.getString("description"),
                    document.namespaces(),
                    document.classes(),
                    document.properties(),
                    rs.getString("created_by"),
                    rs.getString("updated_by"),
                    rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant());
        } catch (Exception failure) {
            throw new DataAccessResourceFailureException(
                    "Stored ontology draft document could not be read", failure);
        }
    };

    private final JdbcTemplate jdbcTemplate;

    public JdbcOntologyDraftRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<OntologyDraft> findDraft(String tenantId, String ontologyId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_drafts WHERE tenant_id = ? AND ontology_id = ?",
                DRAFT_MAPPER, tenantId, ontologyId).stream().findFirst();
    }

    @Override
    public Optional<OntologyDraft> findDraftForUpdate(String tenantId, String ontologyId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_drafts WHERE tenant_id = ? AND ontology_id = ? FOR UPDATE",
                DRAFT_MAPPER, tenantId, ontologyId).stream().findFirst();
    }

    @Override
    public List<OntologyDraft> listDrafts(String tenantId, String ownerActorId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_drafts WHERE tenant_id = ? AND owner_actor_id = ? "
                        + "ORDER BY ontology_id",
                DRAFT_MAPPER, tenantId, ownerActorId);
    }

    @Override
    public boolean insertDraft(OntologyDraft draft) {
        return jdbcTemplate.update(
                "INSERT INTO syntology.ontology_drafts (tenant_id, ontology_id, owner_actor_id, revision, "
                        + "name, description, document_json, created_by, updated_by, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
                draft.tenantId(), draft.ontologyId(), draft.ownerActorId(), draft.revision(),
                draft.name(), draft.description(), documentJson(draft), draft.createdBy(), draft.updatedBy(),
                Timestamp.from(draft.createdAt()), Timestamp.from(draft.updatedAt())) == 1;
    }

    @Override
    public boolean updateDraft(String tenantId, String ontologyId, String ownerActorId,
                               long expectedRevision, OntologyDraft updated) {
        return jdbcTemplate.update(
                "UPDATE syntology.ontology_drafts SET revision = ?, name = ?, description = ?, "
                        + "document_json = ?, updated_by = ?, updated_at = ? WHERE tenant_id = ? "
                        + "AND ontology_id = ? AND owner_actor_id = ? AND revision = ?",
                updated.revision(), updated.name(), updated.description(), documentJson(updated),
                updated.updatedBy(), Timestamp.from(updated.updatedAt()), tenantId, ontologyId,
                ownerActorId, expectedRevision) == 1;
    }

    private static String documentJson(OntologyDraft draft) {
        try {
            return MAPPER.writeValueAsString(new DraftDocument(
                    draft.namespaces(), draft.classes(), draft.properties()));
        } catch (Exception failure) {
            throw new IllegalStateException("Could not serialize ontology draft document", failure);
        }
    }

    private record DraftDocument(
            List<String> namespaces,
            List<OntologyDraftClass> classes,
            List<OntologyDraftProperty> properties
    ) {
    }
}
