package org.synanton.syntology.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.synanton.common.jwt.SubjectAssertion;
import org.synanton.common.tenant.TenantContext;
import org.synanton.syntology.app.SyntologyApplication;
import org.synanton.syntology.domain.model.ontology.OntologyDraft;
import org.synanton.syntology.domain.model.ontology.OntologyDraftClass;
import org.synanton.syntology.domain.model.ontology.OntologyDraftContent;
import org.synanton.syntology.domain.model.ontology.OntologyDraftProperty;
import org.synanton.syntology.domain.port.out.OntologyDraftRepository;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationRun;
import org.synanton.syntology.domain.service.OntologyAuthoringConflictException;
import org.synanton.syntology.domain.service.OntologyDraftPublicationService;
import org.synanton.syntology.domain.service.OntologyDraftService;
import org.synanton.syntology.domain.service.OntologyDraftValidationService;
import org.synanton.syntology.domain.service.OntologyDraftValidationWorker;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        classes = SyntologyApplication.class,
        properties = "spring.datasource.driver-class-name=org.postgresql.Driver")
@ActiveProfiles("test")
@Testcontainers
@Timeout(600)
class OntologyDraftPostgresIntegrationTest {
    static {
        System.setProperty("api.version", "1.40");
    }

    private static final String TENANT = "ontology-postgres";
    private static final String ACTOR = "actor:owner";
    private static final String RUN_ID = UUID.randomUUID().toString();

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withLabels(Map.of("ogce.dev", "true", "ogce.run", RUN_ID));

    @Autowired
    private OntologyDraftService draftService;
    @Autowired
    private OntologyDraftRepository draftRepository;
    @Autowired
    private OntologyDraftValidationService validationService;
    @Autowired
    private OntologyDraftValidationWorker validationWorker;
    @Autowired
    private OntologyDraftPublicationService publicationService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.url", POSTGRES::getJdbcUrl);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
        registry.add("spring.flyway.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.locations", () -> "classpath:db/syntology-migration");
    }

    @AfterEach
    void clearContext() {
        TenantContext.clear();
    }

    @Test
    void postgres_concurrentDraftUpdates_persistExactlyOneCasWinner() throws Exception {
        String ontologyId = "ontology:pg-" + UUID.randomUUID();
        actor(TENANT, ACTOR);
        draftService.createOntologyDraft(ontologyId, content("Base"));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<String>> attempts = List.of(
                    executor.submit(() -> concurrentUpdate(ontologyId, "Writer A", start)),
                    executor.submit(() -> concurrentUpdate(ontologyId, "Writer B", start)));
            start.countDown();
            assertThat(List.of(attempts.get(0).get(), attempts.get(1).get()))
                    .containsExactlyInAnyOrder("updated", "conflict");
        } finally {
            executor.shutdownNow();
        }
        actor(TENANT, ACTOR);
        OntologyDraft persisted = draftRepository.findDraft(TENANT, ontologyId).orElseThrow();
        assertThat(persisted.revision()).isEqualTo(2);
        assertThat(persisted.name()).isIn("Writer A", "Writer B");

        actor("other-tenant", ACTOR);
        assertThat(draftRepository.findDraft("other-tenant", ontologyId)).isEmpty();
    }

    @Test
    void postgres_concurrentPublicationReplaysOneImmutableRelease() throws Exception {
        String ontologyId = "ontology:pg-pub-" + UUID.randomUUID();
        String version = "pg-" + UUID.randomUUID().toString().substring(0, 8);
        actor(TENANT, ACTOR);
        draftService.createOntologyDraft(ontologyId, content("Concurrent Publication"));
        OntologyDraftValidationRun run = validationService.submit(ontologyId, 1);
        assertThat(validationWorker.processNext()).isTrue();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<String>> attempts = List.of(
                    executor.submit(() -> concurrentPublication(
                            ontologyId, run.validationRunId(), version, start)),
                    executor.submit(() -> concurrentPublication(
                            ontologyId, run.validationRunId(), version, start)));
            start.countDown();
            assertThat(attempts.get(0).get()).isEqualTo(attempts.get(1).get());
        } finally {
            executor.shutdownNow();
        }
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM syntology.ontology_draft_publications "
                        + "WHERE tenant_id = ? AND version = ?",
                Integer.class, TENANT, version)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM syntology.ontology_versions "
                        + "WHERE tenant_id = ? AND version = ?",
                Integer.class, TENANT, version)).isEqualTo(1);
    }

    private String concurrentPublication(
            String ontologyId, String validationRunId, String version, CountDownLatch start) {
        actor(TENANT, ACTOR);
        try {
            start.await();
            return publicationService.publishDraft(
                    ontologyId, 1L, validationRunId, version, null, null).releaseId();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        } finally {
            TenantContext.clear();
        }
    }

    private String concurrentUpdate(String ontologyId, String name, CountDownLatch start) {
        actor(TENANT, ACTOR);
        try {
            start.await();
            try {
                draftService.updateDraft(ontologyId, 1, content(name));
                return "updated";
            } catch (OntologyAuthoringConflictException conflict) {
                return "conflict";
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        } finally {
            TenantContext.clear();
        }
    }

    private static OntologyDraftContent content(String name) {
        return new OntologyDraftContent(
                name, "draft", List.of("urn:pg:namespace:"),
                List.of(new OntologyDraftClass("urn:pg:Thing", "Thing", List.of(), List.of(), Map.of())),
                List.of(new OntologyDraftProperty(
                        "urn:pg:relates", "relates", List.of("related"),
                        "urn:pg:Thing", "urn:pg:Thing", Map.of(), List.of())));
    }

    private static void actor(String tenantId, String actorId) {
        TenantContext.clear();
        TenantContext.set(new SubjectAssertion(actorId, 1, List.of(), tenantId,
                Instant.parse("2030-01-01T00:00:00Z")));
    }
}
