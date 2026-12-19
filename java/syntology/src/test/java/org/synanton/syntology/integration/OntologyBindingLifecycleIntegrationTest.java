package org.synanton.syntology.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.synanton.common.jwt.SubjectAssertion;
import org.synanton.common.tenant.TenantContext;
import org.synanton.syntology.app.SyntologyApplication;
import org.synanton.syntology.domain.model.OntologyVersion;
import org.synanton.syntology.domain.model.ontology.OntologyBinding;
import org.synanton.syntology.domain.model.ontology.OntologyBindingAuditEvent;
import org.synanton.syntology.domain.model.ontology.OntologyBindingOperation;
import org.synanton.syntology.domain.model.ontology.OntologyBindingRevision;
import org.synanton.syntology.domain.model.ontology.OntologyBindingState;
import org.synanton.syntology.domain.model.project.ProjectArtifact;
import org.synanton.syntology.domain.model.project.ProjectManifest;
import org.synanton.syntology.domain.model.project.ProjectRelease;
import org.synanton.syntology.domain.port.out.MetadataRepository;
import org.synanton.syntology.domain.service.OntologyBindingException;
import org.synanton.syntology.domain.service.OntologyBindingService;
import org.synanton.syntology.domain.service.ProjectManifestValidator;
import org.synanton.syntology.domain.service.ProjectReleaseService;
import org.synanton.syntology.domain.service.ProjectService;
import org.synanton.syntology.domain.service.ProjectValidationService;
import org.synanton.syntology.infra.jdbc.JdbcOntologyBindingRepository;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

@SpringBootTest(classes = SyntologyApplication.class, properties = "syntology.auth.enabled=true")
@ActiveProfiles("test")
class OntologyBindingLifecycleIntegrationTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String TENANT = "binding-tenant-a";
    private static final String ACTOR = "actor:binding-owner";
    private static final String RELEASE_DIGEST = "a".repeat(64);
    private static final byte[] CONTENT = "{\"terms\":[]}".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private OntologyBindingService bindingService;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private ProjectValidationService validationService;
    @Autowired
    private ProjectReleaseService projectReleaseService;
    @Autowired
    private ProjectManifestValidator manifestValidator;
    @Autowired
    private MetadataRepository metadataRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @SpyBean
    private JdbcOntologyBindingRepository bindingRepository;

    @BeforeEach
    void clearBindings() {
        jdbcTemplate.update("DELETE FROM syntology.ontology_binding_audit");
        jdbcTemplate.update("DELETE FROM syntology.ontology_binding_revisions");
        jdbcTemplate.update("DELETE FROM syntology.ontology_bindings");
    }

    @AfterEach
    void clearContext() {
        TenantContext.clear();
    }

    @Test
    void createUpdateRevokeReactivatePreservesImmutableHistoryAndAudit() throws Exception {
        Target firstTarget = createRelease(TENANT, ACTOR, "insurance-core");
        Target secondTarget = createRelease(TENANT, ACTOR, "insurance-core");
        actor(TENANT, ACTOR);

        OntologyBindingRevision created = bindingService.createWorkspaceDefault(
                firstTarget.projectReleaseId(), firstTarget.projectReleaseDigest(),
                firstTarget.ontologyId(), firstTarget.ontologyReleaseId(),
                firstTarget.ontologyReleaseDigest(), "profile-v1", "initial");
        assertThat(created.revision()).isEqualTo(1);
        assertThat(created.state()).isEqualTo(OntologyBindingState.ACTIVE);
        assertThat(created.scopeType().name()).isEqualTo("WORKSPACE_DEFAULT");
        assertThat(created.scopeKey()).isEqualTo(TENANT);
        assertThat(created.ownerActorId()).isEqualTo(ACTOR);
        assertThat(created.projectReleaseId()).isEqualTo(firstTarget.projectReleaseId());
        assertThat(created.projectReleaseDigest()).isEqualTo(firstTarget.projectReleaseDigest());
        assertThat(created.ontologyId()).isEqualTo("insurance-core");
        assertThat(created.ontologyReleaseId()).isEqualTo(firstTarget.ontologyReleaseId());
        assertThat(created.ontologyReleaseDigest()).isEqualTo(firstTarget.ontologyReleaseDigest());
        String bindingId = created.bindingId();

        OntologyBinding head = bindingService.getBinding(bindingId);
        assertThat(head.currentRevision()).isEqualTo(1);
        assertThat(head.state()).isEqualTo(OntologyBindingState.ACTIVE);
        assertThat(bindingService.listBindings()).singleElement()
                .extracting(OntologyBinding::bindingId).isEqualTo(bindingId);
        assertThat(bindingService.listRevisions(bindingId)).extracting(OntologyBindingRevision::revision)
                .containsExactly(1L);
        assertThat(bindingService.listAudit(bindingId)).singleElement().satisfies(audit -> {
            assertThat(audit.operation()).isEqualTo(OntologyBindingOperation.CREATE);
            assertThat(audit.previousRevision()).isNull();
            assertThat(audit.previousState()).isNull();
            assertThat(audit.newState()).isEqualTo(OntologyBindingState.ACTIVE);
            assertThat(audit.outcome()).isEqualTo("COMMITTED");
        });

        OntologyBindingRevision updated = bindingService.updateBinding(
                bindingId, 1, secondTarget.projectReleaseId(), secondTarget.projectReleaseDigest(),
                secondTarget.ontologyId(), secondTarget.ontologyReleaseId(),
                secondTarget.ontologyReleaseDigest(), null, "switch target");
        assertThat(updated.revision()).isEqualTo(2);
        assertThat(updated.bindingId()).isEqualTo(bindingId);
        assertThat(updated.projectReleaseId()).isEqualTo(secondTarget.projectReleaseId());
        assertThat(bindingService.getBinding(bindingId).currentRevision()).isEqualTo(2);
        assertThat(bindingService.getRevision(bindingId, 1).projectReleaseId())
                .isEqualTo(firstTarget.projectReleaseId());
        assertThat(bindingService.getRevision(bindingId, 1).state())
                .isEqualTo(OntologyBindingState.ACTIVE);
        assertThat(bindingService.listRevisions(bindingId)).extracting(OntologyBindingRevision::revision)
                .containsExactly(2L, 1L);

        OntologyBindingRevision revoked = bindingService.revokeBinding(bindingId, 2, "retired");
        assertThat(revoked.revision()).isEqualTo(3);
        assertThat(revoked.state()).isEqualTo(OntologyBindingState.REVOKED);
        assertThat(revoked.projectReleaseId()).isEqualTo(secondTarget.projectReleaseId());
        assertThat(bindingService.getBinding(bindingId).state()).isEqualTo(OntologyBindingState.REVOKED);
        assertThat(bindingService.getRevision(bindingId, 2).state()).isEqualTo(OntologyBindingState.ACTIVE);
        assertCode(() -> bindingService.updateBinding(
                bindingId, 3, firstTarget.projectReleaseId(), firstTarget.projectReleaseDigest(),
                firstTarget.ontologyId(), firstTarget.ontologyReleaseId(),
                firstTarget.ontologyReleaseDigest(), null, null), "BINDING_NOT_ACTIVE");
        assertCode(() -> bindingService.revokeBinding(bindingId, 3, "again"),
                "BINDING_NOT_ACTIVE");

        OntologyBindingRevision reactivated = bindingService.reactivateBinding(
                bindingId, 3, firstTarget.projectReleaseId(), firstTarget.projectReleaseDigest(),
                firstTarget.ontologyId(), firstTarget.ontologyReleaseId(),
                firstTarget.ontologyReleaseDigest(), "profile-v1", "restored");
        assertThat(reactivated.revision()).isEqualTo(4);
        assertThat(reactivated.state()).isEqualTo(OntologyBindingState.ACTIVE);
        assertThat(reactivated.bindingId()).isEqualTo(bindingId);
        assertThat(bindingService.getBinding(bindingId).currentRevision()).isEqualTo(4);
        assertThat(bindingService.getRevision(bindingId, 3).state()).isEqualTo(OntologyBindingState.REVOKED);
        assertThat(bindingService.getRevision(bindingId, 3).projectReleaseId())
                .isEqualTo(secondTarget.projectReleaseId());
        assertCode(() -> bindingService.reactivateBinding(
                bindingId, 4, firstTarget.projectReleaseId(), firstTarget.projectReleaseDigest(),
                firstTarget.ontologyId(), firstTarget.ontologyReleaseId(),
                firstTarget.ontologyReleaseDigest(), null, null), "BINDING_NOT_ACTIVE");
        assertThat(bindingService.listRevisions(bindingId)).extracting(OntologyBindingRevision::revision)
                .containsExactly(4L, 3L, 2L, 1L);

        List<OntologyBindingAuditEvent> audit = bindingService.listAudit(bindingId);
        assertThat(audit).extracting(OntologyBindingAuditEvent::operation).containsExactly(
                OntologyBindingOperation.CREATE, OntologyBindingOperation.UPDATE,
                OntologyBindingOperation.REVOKE, OntologyBindingOperation.REACTIVATE);
        assertThat(audit).extracting(OntologyBindingAuditEvent::revision)
                .containsExactly(1L, 2L, 3L, 4L);
        assertThat(audit).extracting(OntologyBindingAuditEvent::previousRevision)
                .containsExactly(null, 1L, 2L, 3L);
        assertThat(audit).extracting(OntologyBindingAuditEvent::previousState).containsExactly(
                null, OntologyBindingState.ACTIVE, OntologyBindingState.ACTIVE,
                OntologyBindingState.REVOKED);
        assertThat(audit).extracting(OntologyBindingAuditEvent::newState).containsExactly(
                OntologyBindingState.ACTIVE, OntologyBindingState.ACTIVE,
                OntologyBindingState.REVOKED, OntologyBindingState.ACTIVE);
        assertThat(audit).allSatisfy(event -> {
            assertThat(event.actorId()).isEqualTo(ACTOR);
            assertThat(event.outcome()).isEqualTo("COMMITTED");
            assertThat(event.projectReleaseId()).isNotBlank();
            assertThat(event.projectReleaseDigest()).startsWith("sha256:");
            assertThat(event.ontologyId()).isEqualTo("insurance-core");
        });
        assertThat(audit.get(2).projectReleaseId()).isEqualTo(secondTarget.projectReleaseId());
        assertThat(audit.get(3).projectReleaseId()).isEqualTo(firstTarget.projectReleaseId());
    }

    @Test
    void concurrentWorkspaceDefaultCreationByDifferentOwnersHasOneWinner() throws Exception {
        Target targetA = createRelease(TENANT, "actor:owner-a", "insurance-core");
        Target targetB = createRelease(TENANT, "actor:owner-b", "insurance-core");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<String>> attempts = List.of(
                    executor.submit(() -> concurrentCreate(
                            "actor:owner-a", targetA, start)),
                    executor.submit(() -> concurrentCreate(
                            "actor:owner-b", targetB, start)));
            start.countDown();
            assertThat(List.of(attempts.get(0).get(), attempts.get(1).get()))
                    .contains("ok")
                    .allSatisfy(result -> assertThat(result)
                            .isIn("ok", "BINDING_CONFLICT", "RESOURCE_NOT_FOUND"));
        } finally {
            executor.shutdownNow();
        }
        assertThat(count("ontology_bindings", TENANT)).isEqualTo(1);
        assertThat(count("ontology_binding_revisions", TENANT)).isEqualTo(1);
        assertThat(count("ontology_binding_audit", TENANT)).isEqualTo(1);
        Integer winnerHeads = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM syntology.ontology_bindings "
                        + "WHERE tenant_id = ? AND current_revision = 1 AND state = 'ACTIVE'",
                Integer.class, TENANT);
        assertThat(winnerHeads).isEqualTo(1);
        Integer winnerRevisions = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM syntology.ontology_binding_revisions "
                        + "WHERE tenant_id = ? AND revision = 1 AND state = 'ACTIVE'",
                Integer.class, TENANT);
        assertThat(winnerRevisions).isEqualTo(1);
        Integer winnerAudits = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM syntology.ontology_binding_audit "
                        + "WHERE tenant_id = ? AND revision = 1 AND operation = 'CREATE' "
                        + "AND outcome = 'COMMITTED'",
                Integer.class, TENANT);
        assertThat(winnerAudits).isEqualTo(1);
    }

    @Test
    void databaseInvariantsMatchHeadsRevisionsAndAuditAcrossLifecycle() throws Exception {
        Target first = createRelease(TENANT, ACTOR, "insurance-core");
        Target second = createRelease(TENANT, ACTOR, "insurance-core");
        actor(TENANT, ACTOR);
        OntologyBindingRevision created = bindingService.createWorkspaceDefault(
                first.projectReleaseId(), first.projectReleaseDigest(), first.ontologyId(),
                first.ontologyReleaseId(), first.ontologyReleaseDigest(), null, "initial");
        bindingService.updateBinding(created.bindingId(), 1, second.projectReleaseId(),
                second.projectReleaseDigest(), second.ontologyId(), second.ontologyReleaseId(),
                second.ontologyReleaseDigest(), null, "update");
        bindingService.revokeBinding(created.bindingId(), 2, "revoke");
        bindingService.reactivateBinding(created.bindingId(), 3, first.projectReleaseId(),
                first.projectReleaseDigest(), first.ontologyId(), first.ontologyReleaseId(),
                first.ontologyReleaseDigest(), null, "reactivate");

        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM syntology.ontology_bindings b
                LEFT JOIN syntology.ontology_binding_revisions r
                  ON r.tenant_id = b.tenant_id AND r.binding_id = b.binding_id
                 AND r.revision = b.current_revision
                WHERE r.revision IS NULL OR r.state <> b.state
                """, Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM syntology.ontology_binding_audit a
                LEFT JOIN syntology.ontology_binding_revisions r
                  ON r.tenant_id = a.tenant_id AND r.binding_id = a.binding_id
                 AND r.revision = a.revision
                WHERE r.revision IS NULL
                """, Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM syntology.ontology_binding_revisions r
                LEFT JOIN syntology.ontology_binding_audit a
                  ON a.tenant_id = r.tenant_id AND a.binding_id = r.binding_id
                 AND a.revision = r.revision
                WHERE a.event_id IS NULL
                """, Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM (
                    SELECT tenant_id, binding_id
                    FROM syntology.ontology_binding_revisions
                    GROUP BY tenant_id, binding_id
                    HAVING MIN(revision) <> 1
                        OR MAX(revision) <> COUNT(*)
                        OR COUNT(*) <> COUNT(DISTINCT revision)
                ) gaps
                """, Integer.class)).isZero();
    }

    @Test
    void concurrentUpdateAndRevokeAgainstSameRevisionHaveExactlyOneWinner() throws Exception {
        Target target = createRelease(TENANT, ACTOR, "insurance-core");
        actor(TENANT, ACTOR);
        OntologyBindingRevision created = bindingService.createWorkspaceDefault(
                target.projectReleaseId(), target.projectReleaseDigest(), target.ontologyId(),
                target.ontologyReleaseId(), target.ontologyReleaseDigest(), null, null);
        String bindingId = created.bindingId();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<String>> attempts = List.of(
                    executor.submit(() -> concurrentUpdate(bindingId, target, start)),
                    executor.submit(() -> concurrentRevoke(bindingId, start)));
            start.countDown();
            assertThat(List.of(attempts.get(0).get(), attempts.get(1).get()))
                    .containsExactlyInAnyOrder("ok", "BINDING_CONFLICT");
        } finally {
            executor.shutdownNow();
        }
        OntologyBinding head = bindingService.getBinding(bindingId);
        assertThat(head.currentRevision()).isEqualTo(2);
        assertThat(head.state()).isIn(OntologyBindingState.ACTIVE, OntologyBindingState.REVOKED);
        assertThat(bindingService.listRevisions(bindingId)).hasSize(2);
        assertThat(bindingService.listAudit(bindingId)).hasSize(2);
        assertThat(bindingService.getRevision(bindingId, 1).revision()).isEqualTo(1);
    }

    @Test
    void concurrentReactivationsFromRevokedHeadHaveExactlyOneWinner() throws Exception {
        Target target = createRelease(TENANT, ACTOR, "insurance-core");
        actor(TENANT, ACTOR);
        OntologyBindingRevision created = bindingService.createWorkspaceDefault(
                target.projectReleaseId(), target.projectReleaseDigest(), target.ontologyId(),
                target.ontologyReleaseId(), target.ontologyReleaseDigest(), null, null);
        bindingService.revokeBinding(created.bindingId(), 1, "retire");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<String>> attempts = List.of(
                    executor.submit(() -> concurrentReactivate(created.bindingId(), target, start)),
                    executor.submit(() -> concurrentReactivate(created.bindingId(), target, start)));
            start.countDown();
            assertThat(List.of(attempts.get(0).get(), attempts.get(1).get()))
                    .containsExactlyInAnyOrder("ok", "BINDING_CONFLICT");
        } finally {
            executor.shutdownNow();
        }
        OntologyBinding head = bindingService.getBinding(created.bindingId());
        assertThat(head.currentRevision()).isEqualTo(3);
        assertThat(head.state()).isEqualTo(OntologyBindingState.ACTIVE);
        assertThat(bindingService.listRevisions(created.bindingId())).hasSize(3);
        assertThat(bindingService.listAudit(created.bindingId())).hasSize(3);
    }

    @Test
    void ownerTenantAndTargetValidationFailClosedWithoutLeaks() throws Exception {
        Target target = createRelease(TENANT, ACTOR, "insurance-core");
        actor(TENANT, ACTOR);
        OntologyBindingRevision created = bindingService.createWorkspaceDefault(
                target.projectReleaseId(), target.projectReleaseDigest(), target.ontologyId(),
                target.ontologyReleaseId(), target.ontologyReleaseDigest(), null, null);
        String bindingId = created.bindingId();

        actor(TENANT, "actor:other");
        assertCode(() -> bindingService.getBinding(bindingId), "RESOURCE_NOT_FOUND");
        assertCode(() -> bindingService.listRevisions(bindingId), "RESOURCE_NOT_FOUND");
        assertCode(() -> bindingService.listAudit(bindingId), "RESOURCE_NOT_FOUND");
        assertCode(() -> bindingService.updateBinding(
                bindingId, 1, target.projectReleaseId(), target.projectReleaseDigest(),
                target.ontologyId(), target.ontologyReleaseId(), target.ontologyReleaseDigest(),
                null, null), "RESOURCE_NOT_FOUND");
        assertCode(() -> bindingService.revokeBinding(bindingId, 1, "no"), "RESOURCE_NOT_FOUND");
        assertThat(bindingService.listBindings()).isEmpty();

        actor("binding-other-tenant", ACTOR);
        assertCode(() -> bindingService.getBinding(bindingId), "RESOURCE_NOT_FOUND");
        assertCode(() -> bindingService.listRevisions(bindingId), "RESOURCE_NOT_FOUND");
        assertThat(bindingService.listBindings()).isEmpty();
        assertCode(() -> bindingService.createWorkspaceDefault(
                target.projectReleaseId(), target.projectReleaseDigest(), target.ontologyId(),
                target.ontologyReleaseId(), target.ontologyReleaseDigest(), null, null),
                "BINDING_PROJECT_RELEASE_NOT_FOUND");

        actor(TENANT, ACTOR);
        assertCode(() -> bindingService.updateBinding(
                bindingId, 1, target.projectReleaseId(), "b".repeat(64), target.ontologyId(),
                target.ontologyReleaseId(), target.ontologyReleaseDigest(), null, null),
                "BINDING_DIGEST_MISMATCH");
        assertCode(() -> bindingService.updateBinding(
                bindingId, 1, "", target.projectReleaseDigest(), target.ontologyId(),
                target.ontologyReleaseId(), target.ontologyReleaseDigest(), null, null),
                "BINDING_TARGET_INVALID");
        assertCode(() -> bindingService.updateBinding(
                bindingId, 1, "release:missing", target.projectReleaseDigest(), target.ontologyId(),
                target.ontologyReleaseId(), target.ontologyReleaseDigest(), null, null),
                "BINDING_PROJECT_RELEASE_NOT_FOUND");
        assertCode(() -> bindingService.updateBinding(
                bindingId, 1, target.projectReleaseId(), target.projectReleaseDigest(),
                "missing-ontology", target.ontologyReleaseId(), target.ontologyReleaseDigest(),
                null, null), "BINDING_ONTOLOGY_MODULE_NOT_FOUND");
        assertCode(() -> bindingService.updateBinding(
                bindingId, 1, target.projectReleaseId(), target.projectReleaseDigest(),
                target.ontologyId(), target.ontologyReleaseId(), target.ontologyReleaseDigest(),
                "x".repeat(129), null), "BINDING_TARGET_INVALID");
    }

    @Test
    void failedAuditRollsBackNewBindingRows() throws Exception {
        Target target = createRelease(TENANT, ACTOR, "insurance-core");
        actor(TENANT, ACTOR);
        doThrow(new DataAccessResourceFailureException("audit unavailable"))
                .when(bindingRepository).insertAudit(any());
        assertThatThrownBy(() -> bindingService.createWorkspaceDefault(
                target.projectReleaseId(), target.projectReleaseDigest(), target.ontologyId(),
                target.ontologyReleaseId(), target.ontologyReleaseDigest(), null, null))
                .isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(count("ontology_bindings", TENANT)).isZero();
        assertThat(count("ontology_binding_revisions", TENANT)).isZero();
        assertThat(count("ontology_binding_audit", TENANT)).isZero();
    }

    @Test
    void failedAuditRollsBackUpdateRevisionAndHeadChange() throws Exception {
        Target first = createRelease(TENANT, ACTOR, "insurance-core");
        Target second = createRelease(TENANT, ACTOR, "insurance-core");
        actor(TENANT, ACTOR);
        OntologyBindingRevision created = bindingService.createWorkspaceDefault(
                first.projectReleaseId(), first.projectReleaseDigest(), first.ontologyId(),
                first.ontologyReleaseId(), first.ontologyReleaseDigest(), null, "initial");
        doThrow(new DataAccessResourceFailureException("audit unavailable"))
                .when(bindingRepository).insertAudit(any());
        assertThatThrownBy(() -> bindingService.updateBinding(
                created.bindingId(), 1, second.projectReleaseId(), second.projectReleaseDigest(),
                second.ontologyId(), second.ontologyReleaseId(), second.ontologyReleaseDigest(),
                null, "update"))
                .isInstanceOf(DataAccessResourceFailureException.class);
        actor(TENANT, ACTOR);
        OntologyBinding head = bindingService.getBinding(created.bindingId());
        assertThat(head.currentRevision()).isEqualTo(1);
        assertThat(head.state()).isEqualTo(OntologyBindingState.ACTIVE);
        assertThat(bindingService.listRevisions(created.bindingId())).hasSize(1);
        assertThat(bindingService.getRevision(created.bindingId(), 1).projectReleaseId())
                .isEqualTo(first.projectReleaseId());
        assertThat(bindingService.listAudit(created.bindingId())).hasSize(1);
    }

    private String concurrentCreate(String actorId, Target target, CountDownLatch start) {
        actor(TENANT, actorId);
        try {
            start.await();
            bindingService.createWorkspaceDefault(
                    target.projectReleaseId(), target.projectReleaseDigest(), target.ontologyId(),
                    target.ontologyReleaseId(), target.ontologyReleaseDigest(), null, "race");
            return "ok";
        } catch (OntologyBindingException conflict) {
            return conflict.code();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        } finally {
            TenantContext.clear();
        }
    }

    private String concurrentUpdate(String bindingId, Target target, CountDownLatch start) {
        actor(TENANT, ACTOR);
        try {
            start.await();
            bindingService.updateBinding(bindingId, 1, target.projectReleaseId(),
                    target.projectReleaseDigest(), target.ontologyId(),
                    target.ontologyReleaseId(), target.ontologyReleaseDigest(), null, "race");
            return "ok";
        } catch (OntologyBindingException conflict) {
            return conflict.code();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        } finally {
            TenantContext.clear();
        }
    }

    private String concurrentRevoke(String bindingId, CountDownLatch start) {
        actor(TENANT, ACTOR);
        try {
            start.await();
            bindingService.revokeBinding(bindingId, 1, "race");
            return "ok";
        } catch (OntologyBindingException conflict) {
            return conflict.code();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        } finally {
            TenantContext.clear();
        }
    }

    private String concurrentReactivate(String bindingId, Target target, CountDownLatch start) {
        actor(TENANT, ACTOR);
        try {
            start.await();
            bindingService.reactivateBinding(bindingId, 2, target.projectReleaseId(),
                    target.projectReleaseDigest(), target.ontologyId(),
                    target.ontologyReleaseId(), target.ontologyReleaseDigest(), null, "race");
            return "ok";
        } catch (OntologyBindingException conflict) {
            return conflict.code();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        } finally {
            TenantContext.clear();
        }
    }

    private int count(String table, String tenantId) {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM syntology." + table + " WHERE tenant_id = ?",
                Integer.class, tenantId);
        return value == null ? 0 : value;
    }

    private static void assertCode(Runnable action, String code) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(OntologyBindingException.class,
                        failure -> assertThat(failure.code()).isEqualTo(code));
    }

    private Target createRelease(String tenantId, String actorId, String ontologyId) throws Exception {
        actor(tenantId, actorId);
        String projectId = "project:binding-" + UUID.randomUUID();
        String releaseId = "release:" + ontologyId + ":" + UUID.randomUUID();
        projectService.createProject(projectId);
        ProjectArtifact artifact = projectService.createArtifact(projectId, "ontology:" + ontologyId,
                ProjectManifest.ArtifactKind.ONTOLOGY_MODULE, 7, "text/turtle", null,
                "provenance:ontology:7", CONTENT);
        metadataRepository.insert(new OntologyVersion(
                UUID.randomUUID(), tenantId,
                "v-" + UUID.randomUUID().toString().substring(0, 12),
                "Binding target", null, "/graph", "DEPRECATED", Instant.EPOCH, releaseId,
                RELEASE_DIGEST, ontologyId));
        ObjectNode manifest;
        try (var input = getClass().getResourceAsStream(
                "/project-manifests/v1/valid-ontology-project.json")) {
            if (input == null) {
                throw new IllegalStateException("Missing ontology manifest fixture");
            }
            manifest = (ObjectNode) MAPPER.readTree(input);
        }
        manifest.put("project_id", projectId);
        manifest.put("project_revision", 1);
        ((ObjectNode) manifest.get("provenance")).put("created_by", actorId);
        ObjectNode module = (ObjectNode) manifest.withArray("ontology_modules").get(0);
        module.put("ontology_definition_id", ontologyId);
        module.put("ontology_release_id", releaseId);
        module.put("ontology_release_digest", "sha256:" + RELEASE_DIGEST);
        ObjectNode artifactNode = (ObjectNode) manifest.withArray("artifacts").get(0);
        artifactNode.put("artifact_id", artifact.artifactId());
        artifactNode.put("content_digest", artifact.contentDigest());
        String manifestJson = MAPPER.writeValueAsString(manifest);
        manifest.put("manifest_digest", manifestValidator.generateDigest(
                tenantId, actorId, manifestJson).computedDigest());
        manifestJson = MAPPER.writeValueAsString(manifest);
        projectService.createRevision(projectId, 0, manifestJson);
        validationService.validate(projectId, 1);
        ProjectRelease release = projectReleaseService.createRelease(
                projectId, 1, manifest.get("manifest_digest").asText());
        return new Target(release.releaseId(), release.manifestDigest(), ontologyId, releaseId,
                "sha256:" + RELEASE_DIGEST);
    }

    private static void actor(String tenantId, String actorId) {
        TenantContext.clear();
        TenantContext.set(new SubjectAssertion(actorId, 1, List.of(), tenantId,
                Instant.parse("2030-01-01T00:00:00Z")));
    }

    private record Target(
            String projectReleaseId,
            String projectReleaseDigest,
            String ontologyId,
            String ontologyReleaseId,
            String ontologyReleaseDigest
    ) {
    }
}
