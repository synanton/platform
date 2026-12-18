package org.synanton.syntology.infra.jdbc;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.synanton.syntology.domain.model.project.OntologyPipelineProject;
import org.synanton.syntology.domain.model.project.ProjectArtifact;
import org.synanton.syntology.domain.model.project.ProjectManifest;
import org.synanton.syntology.domain.model.project.ProjectRelease;
import org.synanton.syntology.domain.model.project.ProjectRevision;
import org.synanton.syntology.domain.model.project.ProjectValidationRun;
import org.synanton.syntology.domain.port.out.ProjectRepository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

@Repository
public class JdbcProjectRepository implements ProjectRepository {
    private static final RowMapper<OntologyPipelineProject> PROJECT_MAPPER = (rs, rowNum) ->
            new OntologyPipelineProject(
                    rs.getString("tenant_id"),
                    rs.getString("project_id"),
                    rs.getString("owner_actor_id"),
                    rs.getLong("current_revision"),
                    rs.getTimestamp("created_at").toInstant());
    private static final RowMapper<ProjectArtifact> ARTIFACT_MAPPER = (rs, rowNum) -> new ProjectArtifact(
            rs.getString("tenant_id"),
            rs.getString("project_id"),
            rs.getString("artifact_id"),
            ProjectManifest.ArtifactKind.valueOf(rs.getString("artifact_kind")),
            rs.getLong("artifact_revision"),
            rs.getString("content_digest"),
            rs.getString("media_type"),
            rs.getString("profile_id"),
            rs.getString("provenance_ref"),
            rs.getBytes("content"),
            rs.getTimestamp("created_at").toInstant());
    private static final RowMapper<ProjectRevision> REVISION_MAPPER = (rs, rowNum) -> new ProjectRevision(
            rs.getString("tenant_id"),
            rs.getString("project_id"),
            rs.getLong("project_revision"),
            rs.getString("manifest_digest"),
            rs.getString("manifest_json"),
            rs.getString("created_by"),
            rs.getTimestamp("created_at").toInstant());
    private static final RowMapper<ProjectRelease> RELEASE_MAPPER = (rs, rowNum) -> new ProjectRelease(
            rs.getString("tenant_id"),
            rs.getString("release_id"),
            rs.getString("project_id"),
            rs.getLong("project_revision"),
            rs.getString("manifest_digest"),
            rs.getString("manifest_json"),
            rs.getString("validation_run_id"),
            rs.getString("created_by"),
            rs.getTimestamp("created_at").toInstant());
    private static final RowMapper<ProjectValidationRun> VALIDATION_MAPPER = (rs, rowNum) ->
            new ProjectValidationRun(
                    rs.getString("tenant_id"),
                    rs.getString("project_id"),
                    rs.getLong("project_revision"),
                    rs.getString("manifest_digest"),
                    rs.getString("validation_run_id"),
                    rs.getString("validator_version"),
                    rs.getString("profile_version"),
                    rs.getString("ruleset_version"),
                    rs.getString("input_fingerprint"),
                    rs.getString("outcome"),
                    rs.getString("result_digest"),
                    rs.getString("diagnostics_json"),
                    rs.getString("created_by"),
                    rs.getTimestamp("created_at").toInstant());

    private final JdbcTemplate jdbcTemplate;

    public JdbcProjectRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<OntologyPipelineProject> findProject(String tenantId, String projectId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.projects WHERE tenant_id = ? AND project_id = ?",
                PROJECT_MAPPER, tenantId, projectId).stream().findFirst();
    }

    @Override
    public Optional<OntologyPipelineProject> findProjectForUpdate(String tenantId, String projectId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.projects WHERE tenant_id = ? AND project_id = ? FOR UPDATE",
                PROJECT_MAPPER, tenantId, projectId).stream().findFirst();
    }

    @Override
    public List<OntologyPipelineProject> listProjects(String tenantId, String ownerActorId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.projects WHERE tenant_id = ? AND owner_actor_id = ? ORDER BY project_id",
                PROJECT_MAPPER, tenantId, ownerActorId);
    }

    @Override
    public void insertProject(OntologyPipelineProject project) {
        jdbcTemplate.update(
                "INSERT INTO syntology.projects (tenant_id, project_id, owner_actor_id, current_revision, created_at) "
                        + "VALUES (?, ?, ?, ?, ?)",
                project.tenantId(), project.projectId(), project.ownerActorId(), project.currentRevision(),
                Timestamp.from(project.createdAt()));
    }

    @Override
    public boolean advanceHead(
            String tenantId,
            String projectId,
            String ownerActorId,
            long expectedRevision,
            long nextRevision
    ) {
        return jdbcTemplate.update(
                "UPDATE syntology.projects SET current_revision = ? WHERE tenant_id = ? AND project_id = ? "
                        + "AND owner_actor_id = ? AND current_revision = ?",
                nextRevision, tenantId, projectId, ownerActorId, expectedRevision) == 1;
    }

    @Override
    public void insertArtifact(ProjectArtifact artifact) {
        jdbcTemplate.update(
                "INSERT INTO syntology.project_artifacts (tenant_id, project_id, artifact_id, artifact_kind, "
                        + "artifact_revision, content_digest, media_type, profile_id, provenance_ref, content, "
                        + "created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                artifact.tenantId(), artifact.projectId(), artifact.artifactId(), artifact.artifactKind().name(),
                artifact.artifactRevision(), artifact.contentDigest(), artifact.mediaType(), artifact.profileId(),
                artifact.provenanceRef(), artifact.content(), Timestamp.from(artifact.createdAt()));
    }

    @Override
    public Optional<ProjectArtifact> findArtifact(
            String tenantId,
            String projectId,
            String artifactId,
            long artifactRevision
    ) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.project_artifacts WHERE tenant_id = ? AND project_id = ? "
                        + "AND artifact_id = ? AND artifact_revision = ?",
                ARTIFACT_MAPPER, tenantId, projectId, artifactId, artifactRevision).stream().findFirst();
    }

    @Override
    public void insertRevision(ProjectRevision revision) {
        jdbcTemplate.update(
                "INSERT INTO syntology.project_revisions (tenant_id, project_id, project_revision, manifest_digest, "
                        + "manifest_json, created_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                revision.tenantId(), revision.projectId(), revision.projectRevision(), revision.manifestDigest(),
                revision.manifestJson(), revision.createdBy(), Timestamp.from(revision.createdAt()));
    }

    @Override
    public Optional<ProjectRevision> findRevision(String tenantId, String projectId, long projectRevision) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.project_revisions WHERE tenant_id = ? AND project_id = ? "
                        + "AND project_revision = ?",
                REVISION_MAPPER, tenantId, projectId, projectRevision).stream().findFirst();
    }

    @Override
    public List<ProjectRevision> listRevisions(String tenantId, String projectId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.project_revisions WHERE tenant_id = ? AND project_id = ? "
                        + "ORDER BY project_revision DESC",
                REVISION_MAPPER, tenantId, projectId);
    }

    @Override
    public void insertValidationRun(ProjectValidationRun validationRun) {
        jdbcTemplate.update(
                "INSERT INTO syntology.project_validation_runs (tenant_id, project_id, project_revision, "
                        + "manifest_digest, validation_run_id, validator_version, profile_version, ruleset_version, "
                        + "input_fingerprint, outcome, result_digest, diagnostics_json, created_by, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
                validationRun.tenantId(), validationRun.projectId(), validationRun.projectRevision(),
                validationRun.manifestDigest(), validationRun.validationRunId(), validationRun.validatorVersion(),
                validationRun.profileVersion(), validationRun.rulesetVersion(), validationRun.inputFingerprint(),
                validationRun.outcome(), validationRun.resultDigest(), validationRun.diagnosticsJson(),
                validationRun.createdBy(), Timestamp.from(validationRun.createdAt()));
    }

    @Override
    public Optional<ProjectValidationRun> findValidationRunById(String tenantId, String validationRunId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.project_validation_runs WHERE tenant_id = ? AND validation_run_id = ?",
                VALIDATION_MAPPER, tenantId, validationRunId).stream().findFirst();
    }

    @Override
    public Optional<ProjectValidationRun> findValidationRun(
            String tenantId,
            String projectId,
            long projectRevision,
            String validatorVersion,
            String rulesetVersion,
            String inputFingerprint,
            String outcome
    ) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.project_validation_runs WHERE tenant_id = ? AND project_id = ? "
                        + "AND project_revision = ? AND validator_version = ? AND ruleset_version = ? "
                        + "AND input_fingerprint = ? AND outcome = ?",
                VALIDATION_MAPPER, tenantId, projectId, projectRevision, validatorVersion, rulesetVersion,
                inputFingerprint, outcome).stream().findFirst();
    }

    @Override
    public List<ProjectValidationRun> listValidationRuns(String tenantId, String projectId, long projectRevision) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.project_validation_runs WHERE tenant_id = ? AND project_id = ? "
                        + "AND project_revision = ? ORDER BY created_at DESC, validation_run_id",
                VALIDATION_MAPPER, tenantId, projectId, projectRevision);
    }

    @Override
    public void insertProjectRelease(ProjectRelease release) {
        jdbcTemplate.update(
                "INSERT INTO syntology.project_releases (tenant_id, release_id, project_id, project_revision, "
                        + "manifest_digest, manifest_json, validation_run_id, created_by, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
                release.tenantId(), release.releaseId(), release.projectId(), release.projectRevision(),
                release.manifestDigest(), release.manifestJson(), release.validationRunId(), release.createdBy(),
                Timestamp.from(release.createdAt()));
    }

    @Override
    public Optional<ProjectRelease> findProjectReleaseById(String tenantId, String releaseId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.project_releases WHERE tenant_id = ? AND release_id = ?",
                RELEASE_MAPPER, tenantId, releaseId).stream().findFirst();
    }

    @Override
    public Optional<ProjectRelease> findProjectRelease(String tenantId, String projectId, String releaseId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.project_releases WHERE tenant_id = ? AND project_id = ? AND release_id = ?",
                RELEASE_MAPPER, tenantId, projectId, releaseId).stream().findFirst();
    }

    @Override
    public Optional<ProjectRelease> findProjectReleaseByRevision(
            String tenantId, String projectId, long projectRevision) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.project_releases WHERE tenant_id = ? AND project_id = ? "
                        + "AND project_revision = ?",
                RELEASE_MAPPER, tenantId, projectId, projectRevision).stream().findFirst();
    }

    @Override
    public List<ProjectRelease> listProjectReleases(String tenantId, String projectId) {
        return jdbcTemplate.query(
                "SELECT * FROM syntology.project_releases WHERE tenant_id = ? AND project_id = ? "
                        + "ORDER BY project_revision DESC, release_id",
                RELEASE_MAPPER, tenantId, projectId);
    }
}
