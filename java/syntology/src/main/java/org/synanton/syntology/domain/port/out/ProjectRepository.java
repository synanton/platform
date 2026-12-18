package org.synanton.syntology.domain.port.out;

import org.synanton.syntology.domain.model.project.OntologyPipelineProject;
import org.synanton.syntology.domain.model.project.ProjectArtifact;
import org.synanton.syntology.domain.model.project.ProjectRelease;
import org.synanton.syntology.domain.model.project.ProjectRevision;
import org.synanton.syntology.domain.model.project.ProjectValidationRun;

import java.util.List;
import java.util.Optional;

/** Tenant-scoped persistence for authoritative project revisions and release-eligibility evidence. */
public interface ProjectRepository {

    Optional<OntologyPipelineProject> findProject(String tenantId, String projectId);

    Optional<OntologyPipelineProject> findProjectForUpdate(String tenantId, String projectId);

    List<OntologyPipelineProject> listProjects(String tenantId, String ownerActorId);

    void insertProject(OntologyPipelineProject project);

    boolean advanceHead(String tenantId, String projectId, String ownerActorId,
                        long expectedRevision, long nextRevision);

    void insertArtifact(ProjectArtifact artifact);

    Optional<ProjectArtifact> findArtifact(String tenantId, String projectId,
                                           String artifactId, long artifactRevision);

    void insertRevision(ProjectRevision revision);

    Optional<ProjectRevision> findRevision(String tenantId, String projectId, long projectRevision);

    List<ProjectRevision> listRevisions(String tenantId, String projectId);

    void insertValidationRun(ProjectValidationRun validationRun);

    Optional<ProjectValidationRun> findValidationRunById(String tenantId, String validationRunId);

    Optional<ProjectValidationRun> findValidationRun(
            String tenantId,
            String projectId,
            long projectRevision,
            String validatorVersion,
            String rulesetVersion,
            String inputFingerprint,
            String outcome
    );

    List<ProjectValidationRun> listValidationRuns(String tenantId, String projectId, long projectRevision);

    void insertProjectRelease(ProjectRelease release);

    Optional<ProjectRelease> findProjectReleaseById(String tenantId, String releaseId);

    Optional<ProjectRelease> findProjectRelease(String tenantId, String projectId, String releaseId);

    Optional<ProjectRelease> findProjectReleaseByRevision(String tenantId, String projectId, long projectRevision);

    List<ProjectRelease> listProjectReleases(String tenantId, String projectId);
}
