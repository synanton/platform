package org.synanton.syntology.infra.jdbc;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.synanton.syntology.domain.model.ontology.OntologyDraftDiagnostic;
import org.synanton.syntology.domain.model.ontology.OntologyDraftSnapshot;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationOutcome;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationRun;
import org.synanton.syntology.domain.port.out.OntologyDraftValidationRepository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class JdbcOntologyDraftValidationRepository implements OntologyDraftValidationRepository {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<List<OntologyDraftDiagnostic>> DIAGNOSTICS =
            new TypeReference<>() {
            };
    private static final RowMapper<OntologyDraftValidationRun> RUN_MAPPER = (rs, rowNum) -> {
        try {
            Instant startedAt = rs.getTimestamp("started_at") == null
                    ? null : rs.getTimestamp("started_at").toInstant();
            Instant completedAt = rs.getTimestamp("completed_at") == null
                    ? null : rs.getTimestamp("completed_at").toInstant();
            return new OntologyDraftValidationRun(
                    rs.getString("tenant_id"),
                    rs.getString("validation_run_id"),
                    rs.getString("ontology_id"),
                    rs.getLong("draft_revision"),
                    rs.getString("draft_owner_actor_id"),
                    rs.getString("content_digest"),
                    MAPPER.readValue(rs.getString("snapshot_json"), OntologyDraftSnapshot.class),
                    rs.getString("validator_version"),
                    rs.getString("ruleset_version"),
                    OntologyDraftValidationOutcome.valueOf(rs.getString("outcome")),
                    rs.getString("result_digest"),
                    MAPPER.readValue(rs.getString("diagnostics_json"), DIAGNOSTICS),
                    rs.getString("created_by"),
                    rs.getTimestamp("created_at").toInstant(),
                    startedAt,
                    completedAt,
                    rs.getInt("attempt_count"));
        } catch (Exception failure) {
            throw new DataAccessResourceFailureException(
                    "Stored ontology draft validation run could not be read", failure);
        }
    };

    private final JdbcTemplate jdbcTemplate;

    public JdbcOntologyDraftValidationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<OntologyDraftValidationRun> findById(String tenantId, String validationRunId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_draft_validation_runs "
                        + "WHERE tenant_id = ? AND validation_run_id = ?",
                RUN_MAPPER, tenantId, validationRunId).stream().findFirst();
    }

    @Override
    public List<OntologyDraftValidationRun> listByOntology(String tenantId, String ontologyId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_draft_validation_runs "
                        + "WHERE tenant_id = ? AND ontology_id = ? "
                        + "ORDER BY created_at DESC, validation_run_id",
                RUN_MAPPER, tenantId, ontologyId);
    }

    @Override
    public boolean insert(OntologyDraftValidationRun run) {
        try {
            return jdbcTemplate.update(
                    "INSERT INTO syntology.ontology_draft_validation_runs (tenant_id, validation_run_id, "
                            + "ontology_id, draft_revision, draft_owner_actor_id, content_digest, "
                            + "snapshot_json, validator_version, ruleset_version, outcome, result_digest, "
                            + "diagnostics_json, created_by, created_at, started_at, completed_at, "
                            + "attempt_count) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                            + "ON CONFLICT DO NOTHING",
                    run.tenantId(), run.validationRunId(), run.ontologyId(), run.draftRevision(),
                    run.draftOwnerActorId(), run.contentDigest(), MAPPER.writeValueAsString(run.snapshot()),
                    run.validatorVersion(), run.rulesetVersion(), run.outcome().name(), run.resultDigest(),
                    MAPPER.writeValueAsString(run.diagnostics()), run.createdBy(),
                    Timestamp.from(run.createdAt()),
                    run.startedAt() == null ? null : Timestamp.from(run.startedAt()),
                    run.completedAt() == null ? null : Timestamp.from(run.completedAt()),
                    run.attemptCount()) == 1;
        } catch (Exception failure) {
            throw new DataAccessResourceFailureException(
                    "Ontology draft validation run could not be stored", failure);
        }
    }

    @Override
    public Optional<OntologyDraftValidationRun> claimNextQueued(Instant startedAt) {
        List<OntologyDraftValidationRun> queued = jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_draft_validation_runs "
                        + "WHERE outcome = 'QUEUED' ORDER BY created_at, validation_run_id LIMIT 16",
                RUN_MAPPER);
        for (OntologyDraftValidationRun candidate : queued) {
            int updated = jdbcTemplate.update(
                    "UPDATE syntology.ontology_draft_validation_runs SET outcome = 'RUNNING', "
                            + "started_at = ?, attempt_count = attempt_count + 1 "
                            + "WHERE tenant_id = ? AND validation_run_id = ? AND outcome = 'QUEUED'",
                    Timestamp.from(startedAt), candidate.tenantId(), candidate.validationRunId());
            if (updated == 1) {
                return findById(candidate.tenantId(), candidate.validationRunId());
            }
        }
        return Optional.empty();
    }

    @Override
    public List<OntologyDraftValidationRun> listStaleRunning(Instant startedBefore) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.ontology_draft_validation_runs "
                        + "WHERE outcome = 'RUNNING' AND started_at < ? "
                        + "ORDER BY started_at, validation_run_id LIMIT 32",
                RUN_MAPPER, Timestamp.from(startedBefore));
    }

    @Override
    public boolean requeue(String tenantId, String validationRunId, int attemptCount) {
        return jdbcTemplate.update(
                "UPDATE syntology.ontology_draft_validation_runs SET outcome = 'QUEUED', "
                        + "started_at = NULL WHERE tenant_id = ? AND validation_run_id = ? "
                        + "AND outcome = 'RUNNING' AND attempt_count = ?",
                tenantId, validationRunId, attemptCount) == 1;
    }

    @Override
    public boolean complete(
            String tenantId,
            String validationRunId,
            int attemptCount,
            OntologyDraftValidationOutcome outcome,
            String resultDigest,
            List<OntologyDraftDiagnostic> diagnostics,
            Instant completedAt
    ) {
        try {
            return jdbcTemplate.update(
                    "UPDATE syntology.ontology_draft_validation_runs SET outcome = ?, result_digest = ?, "
                            + "diagnostics_json = ?, completed_at = ? WHERE tenant_id = ? "
                            + "AND validation_run_id = ? AND outcome = 'RUNNING' AND attempt_count = ?",
                    outcome.name(), resultDigest, MAPPER.writeValueAsString(diagnostics),
                    Timestamp.from(completedAt), tenantId, validationRunId, attemptCount) == 1;
        } catch (Exception failure) {
            throw new DataAccessResourceFailureException(
                    "Ontology draft validation result could not be stored", failure);
        }
    }
}
