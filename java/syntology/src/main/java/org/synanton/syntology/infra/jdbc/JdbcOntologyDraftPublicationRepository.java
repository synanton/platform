package org.synanton.syntology.infra.jdbc;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.synanton.syntology.domain.model.ontology.OntologyDraftPublication;
import org.synanton.syntology.domain.model.ontology.OntologyDraftSnapshot;
import org.synanton.syntology.domain.port.out.OntologyDraftPublicationRepository;

import java.sql.Timestamp;
import java.util.Optional;

@Repository
public class JdbcOntologyDraftPublicationRepository implements OntologyDraftPublicationRepository {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final RowMapper<OntologyDraftPublication> MAPPER_ROW = (rs, rowNum) -> {
        try {
            return new OntologyDraftPublication(
                    rs.getString("tenant_id"),
                    rs.getString("release_id"),
                    rs.getString("ontology_id"),
                    rs.getString("version"),
                    rs.getLong("draft_revision"),
                    rs.getString("draft_owner_actor_id"),
                    rs.getString("content_digest"),
                    rs.getString("release_digest"),
                    MAPPER.readValue(rs.getString("snapshot_json"), OntologyDraftSnapshot.class),
                    rs.getString("validation_run_id"),
                    rs.getString("validator_version"),
                    rs.getString("ruleset_version"),
                    rs.getString("validation_result_digest"),
                    rs.getString("published_by"),
                    rs.getTimestamp("published_at").toInstant());
        } catch (Exception failure) {
            throw new DataAccessResourceFailureException(
                    "Stored ontology draft publication could not be read", failure);
        }
    };

    private final JdbcTemplate jdbcTemplate;

    public JdbcOntologyDraftPublicationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<OntologyDraftPublication> findByReleaseId(String tenantId, String releaseId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_draft_publications "
                        + "WHERE tenant_id = ? AND release_id = ?",
                MAPPER_ROW, tenantId, releaseId).stream().findFirst();
    }

    @Override
    public Optional<OntologyDraftPublication> findByVersion(String tenantId, String version) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_draft_publications "
                        + "WHERE tenant_id = ? AND version = ?",
                MAPPER_ROW, tenantId, version).stream().findFirst();
    }

    @Override
    public boolean insert(OntologyDraftPublication publication) {
        try {
            return jdbcTemplate.update(
                    "INSERT INTO syntology.ontology_draft_publications (tenant_id, release_id, "
                            + "ontology_id, version, draft_revision, draft_owner_actor_id, "
                            + "content_digest, release_digest, snapshot_json, validation_run_id, "
                            + "validator_version, ruleset_version, validation_result_digest, "
                            + "published_by, published_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                            + "ON CONFLICT DO NOTHING",
                    publication.tenantId(), publication.releaseId(), publication.ontologyId(),
                    publication.version(), publication.draftRevision(),
                    publication.draftOwnerActorId(), publication.contentDigest(),
                    publication.releaseDigest(), MAPPER.writeValueAsString(publication.snapshot()),
                    publication.validationRunId(), publication.validatorVersion(),
                    publication.rulesetVersion(), publication.validationResultDigest(),
                    publication.publishedBy(), Timestamp.from(publication.publishedAt())) == 1;
        } catch (Exception failure) {
            throw new DataAccessResourceFailureException(
                    "Ontology draft publication could not be stored", failure);
        }
    }
}
