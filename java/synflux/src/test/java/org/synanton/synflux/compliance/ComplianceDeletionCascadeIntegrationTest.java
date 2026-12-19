package org.synanton.synflux.compliance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datastax.oss.driver.api.core.CqlSession;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.synanton.common.tenant.TenantContext;
import org.synanton.extraction.engine.ExtractionContext;
import org.synanton.extraction.engine.LlmUsage;
import org.synanton.extraction.engine.QuarantinedLine;
import org.synanton.extraction.engine.TextSegment;
import org.synanton.extraction.engine.capture.CaptureStore;
import org.synanton.extraction.engine.capture.FileSystemCaptureStore;
import org.synanton.ingestioncache.cache.ExtractionCacheEntry;
import org.synanton.ingestioncache.cache.ExtractionCacheStore;
import org.synanton.ingestioncache.client.IngestionCacheClient;
import org.synanton.ingestioncache.compliance.ComplianceDeletionAuditStore;
import org.synanton.ingestioncache.compliance.ComplianceDeletionEvent;
import org.synanton.ingestioncache.compliance.ComplianceDeletionStore;
import org.synanton.ingestioncache.quarantine.QuarantineGeneration;
import org.synanton.ingestioncache.quarantine.QuarantineRecord;
import org.synanton.ingestioncache.quarantine.QuarantineStore;
import org.synanton.synflux.SynfluxCassandraTestSupport;
import org.synanton.synflux.api.ExtractionDocumentController;
import org.synanton.synflux.extraction.capture.FileSystemCaptureCleanup;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Runnable #845/#842 evidence: real Cassandra stores + real tenant-scoped capture files,
 * seven-record-type cascade, cross-tenant/cross-version isolation, retry idempotency, and D5.
 */
@ResourceLock("shared-test-databases")
class ComplianceDeletionCascadeIntegrationTest {

    @TempDir
    Path captureRoot;

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void hardDeleteCoversAllSevenTypesIsolatesTenantsAndPreservesD5Provenance() throws Exception {
        CqlSession session = SynfluxCassandraTestSupport.session();
        IngestionCacheClient cache = new IngestionCacheClient(session);
        QuarantineStore quarantine = new QuarantineStore(session);
        ExtractionCacheStore extractionCache = new ExtractionCacheStore(session);
        ComplianceDeletionAuditStore audit = new ComplianceDeletionAuditStore(session);
        FileSystemCaptureStore capture = new FileSystemCaptureStore(captureRoot);
        ComplianceDeletionStore cascade = new ComplianceDeletionStore(quarantine, cache,
                extractionCache, new FileSystemCaptureCleanup(captureRoot), audit);

        String tenant = "tenant-" + UUID.randomUUID();
        String siblingTenant = "tenant-sibling-" + UUID.randomUUID();
        UUID targetRef = UUID.randomUUID();
        UUID siblingRef = UUID.randomUUID();
        UUID otherTenantRef = UUID.randomUUID();
        UUID targetVersion = UUID.randomUUID();
        UUID siblingVersion = UUID.randomUUID();
        UUID targetGeneration = UUID.randomUUID();
        UUID siblingGeneration = UUID.randomUUID();

        quarantine.createGeneration(staged(tenant, targetVersion, targetGeneration));
        quarantine.createGeneration(staged(tenant, siblingVersion, siblingGeneration));
        quarantine.append(quarantineRecord(tenant, targetVersion, targetGeneration, "target raw"));
        quarantine.append(quarantineRecord(tenant, siblingVersion, siblingGeneration, "sibling raw"));
        quarantine.promote(tenant, targetVersion, targetGeneration, "reviewer", "promote");
        cache.upsertExtractionResult(tenant, targetRef, 0, targetVersion, "[]", "[]", Instant.now());
        cache.upsertExtractionResult(tenant, siblingRef, 0, siblingVersion, "[]", "[]", Instant.now());
        cache.upsertExtractionResult(tenant, otherTenantRef, 0, targetVersion, "[]", "[]",
                Instant.now());
        extractionCache.put(cacheEntry(tenant, targetRef, targetVersion, targetGeneration));
        extractionCache.put(cacheEntry(tenant, siblingRef, siblingVersion, siblingGeneration));
        extractionCache.put(cacheEntry("other-" + tenant, otherTenantRef, targetVersion,
                UUID.randomUUID()));
        writeCapture(capture, tenant, targetVersion);
        writeCapture(capture, tenant, siblingVersion);
        writeCapture(capture, "other-" + tenant, targetVersion);
        Path d5 = repositoryRoot().resolve("evaluation/dev25/development-touched.tsv");
        String d5Before = sha256(Files.readAllBytes(d5));

        ComplianceDeletionStore.DeletionResult result = cascade.hardDeleteSource(
                tenant, targetVersion, targetRef, "privacy-officer", "DSAR deletion");

        assertThat(result.status()).isEqualTo("APPLIED");
        assertThat(result.generations()).isEqualTo(1);
        assertThat(result.quarantineRecords()).isEqualTo(1);
        assertThat(result.extractionResults()).isEqualTo(1);
        assertThat(result.cacheEntries()).isEqualTo(1);
        assertThat(result.captureArtifacts()).isEqualTo(2);
        assertThat(result.captureDirectoryRemoved()).isTrue();
        assertThat(result.devTouchedRetained()).isTrue();
        assertThat(result.steps()).extracting(ComplianceDeletionStore.StepOutcome::recordType)
                .containsExactlyInAnyOrder(ComplianceDeletionStore.RecordType.values());
        assertThat(result.steps()).filteredOn(step ->
                        step.recordType() == ComplianceDeletionStore.RecordType.DEV_TOUCHED_PROVENANCE)
                .singleElement().satisfies(step -> assertThat(step.status())
                    .isEqualTo(ComplianceDeletionStore.StepStatus.RETAINED_BY_D5_EXCEPTION));

        assertThat(quarantine.generations(tenant, targetVersion)).isEmpty();
        assertThat(quarantine.records(tenant, targetVersion)).isEmpty();
        assertThat(quarantine.currentGeneration(tenant, targetVersion)).isEmpty();
        assertThat(cache.listExtractionResults(tenant, targetRef)).isEmpty();
        assertThat(extractionCache.get(tenant, targetVersion, "cache-" + targetRef)).isEmpty();
        assertThat(captureRoot.resolve(sanitize(tenant)).resolve(targetVersion.toString()))
                .doesNotExist();
        // Sibling source version and another tenant are untouched.
        assertThat(quarantine.generations(tenant, siblingVersion)).hasSize(1);
        assertThat(quarantine.records(tenant, siblingVersion)).hasSize(1);
        assertThat(cache.listExtractionResults(tenant, siblingRef)).hasSize(1);
        assertThat(extractionCache.get(tenant, siblingVersion, "cache-" + siblingRef)).isPresent();
        assertThat(captureRoot.resolve(sanitize(tenant)).resolve(siblingVersion.toString()))
                .exists();
        assertThat(cache.listExtractionResults(tenant, otherTenantRef)).hasSize(1);
        assertThat(extractionCache.get("other-" + tenant, targetVersion,
                "cache-" + otherTenantRef)).isPresent();
        assertThat(captureRoot.resolve(sanitize("other-" + tenant))
                .resolve(targetVersion.toString())).exists();

        assertThat(audit.events(tenant, targetVersion))
                .extracting(ComplianceDeletionEvent::eventType)
                .contains("HARD_DELETE_ATTEMPTED", "HARD_DELETE_APPLIED");
        assertThat(sha256(Files.readAllBytes(d5))).isEqualTo(d5Before);
        assertThat(Files.readAllBytes(d5)).isNotEmpty();

        ComplianceDeletionStore.DeletionResult retry = cascade.hardDeleteSource(
                tenant, targetVersion, targetRef, "privacy-officer", "retry");
        assertThat(retry.idempotent()).isTrue();
        assertThat(retry.status()).isEqualTo("IDEMPOTENT");
        assertThat(retry.total()).isZero();
        assertThat(audit.events(tenant, targetVersion))
                .extracting(ComplianceDeletionEvent::eventType)
                .contains("HARD_DELETE_IDEMPOTENT");
        // Sibling data remains untouched after the retry as well.
        assertThat(quarantine.records(tenant, siblingVersion)).hasSize(1);
        assertThat(sha256(Files.readAllBytes(d5))).isEqualTo(d5Before);

        // The normal source tombstone path remains distinct and is not invoked here.
        int tombstoned = quarantine.deleteSource(tenant, siblingVersion,
                QuarantineStore.DeletionMode.TOMBSTONE, "normal source deletion");
        assertThat(tombstoned).isEqualTo(1);
        assertThat(quarantine.records(tenant, siblingVersion)).hasSize(1);
        assertThat(quarantine.generations(tenant, siblingVersion).getFirst().deletionMode())
                .isEqualTo("TOMBSTONE");
    }

    @Test
    void controllerEndpointInvokesWiredHardDeleteAndAuditsOutcome() throws Exception {
        CqlSession session = SynfluxCassandraTestSupport.session();
        IngestionCacheClient cache = new IngestionCacheClient(session);
        QuarantineStore quarantine = new QuarantineStore(session);
        ExtractionCacheStore extractionCache = new ExtractionCacheStore(session);
        ComplianceDeletionAuditStore audit = new ComplianceDeletionAuditStore(session);
        FileSystemCaptureStore capture = new FileSystemCaptureStore(captureRoot);
        ComplianceDeletionStore cascade = new ComplianceDeletionStore(quarantine, cache,
                extractionCache, new FileSystemCaptureCleanup(captureRoot), audit);
        IngestionCacheClient controllerCache = org.mockito.Mockito.mock(
                IngestionCacheClient.class);
        String tenant = "tenant-" + UUID.randomUUID();
        UUID contentRef = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        UUID generation = UUID.randomUUID();
        org.mockito.Mockito.when(controllerCache.readSourceVersion(
                        tenant, "upload", "source-a", "doc.txt", version))
                .thenReturn(java.util.Optional.of(
                        new org.synanton.ingestioncache.domain.SourceVersionRow(
                                tenant, "upload", "source-a", "doc.txt", version, "digest",
                                "rev", Instant.now(), contentRef, generation, "ref")));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(
                new ExtractionDocumentController(controllerCache, quarantine, cascade)).build();
        quarantine.createGeneration(staged(tenant, version, generation));
        quarantine.append(quarantineRecord(tenant, version, generation, "raw"));
        cache.upsertExtractionResult(tenant, contentRef, 0, version, "[]", "[]", Instant.now());
        writeCapture(capture, tenant, version);
        TenantContext.setAnonymous(tenant);

        mvc.perform(post("/v1/extraction/documents/compliance-delete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectorId\":\"upload\",\"sourceId\":\"source-a\","
                                + "\"resourceId\":\"doc.txt\",\"versionId\":\"" + version
                                + "\",\"reason\":\"DSAR\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPLIED"))
                .andExpect(jsonPath("$.devTouchedRetained").value(true))
                .andExpect(jsonPath("$.quarantineRecords").value(1))
                .andExpect(jsonPath("$.acceptedCandidates").value(1))
                .andExpect(jsonPath("$.diagnosticArtifacts").value(2));
        assertThat(quarantine.generations(tenant, version)).isEmpty();
        assertThat(cache.listExtractionResults(tenant, contentRef)).isEmpty();
        assertThat(audit.events(tenant, version)).extracting(ComplianceDeletionEvent::eventType)
                .contains("HARD_DELETE_ATTEMPTED", "HARD_DELETE_APPLIED");
    }

    private static void writeCapture(FileSystemCaptureStore store, String tenant, UUID version) {
        ExtractionContext context = new ExtractionContext(tenant, "doc", java.util.Set.of(),
                version.toString());
        TextSegment segment = new TextSegment("chunk-1", "bad line", 0);
        store.writeQuarantine(context, segment, LlmUsage.NONE,
                List.of(new QuarantinedLine(1, "bad line", "MALFORMED_LINE", "detail",
                        "STRUCTURAL")));
        store.writeParseFailure(context, segment, LlmUsage.NONE, "raw response",
                "content", "parser input", new IllegalStateException("bad parse"));
    }

    private static QuarantineGeneration staged(String tenant, UUID version, UUID generation) {
        return QuarantineGeneration.staged(tenant, version, generation, "doc",
                "extraction-v2", "a".repeat(64), "b".repeat(64), "qwen3-8b-fp8", "rev",
                Instant.now(), UUID.randomUUID());
    }

    private static QuarantineRecord quarantineRecord(String tenant, UUID version, UUID generation,
                                                    String raw) {
        return new QuarantineRecord(tenant, version, generation, 0, 1, "MALFORMED_LINE",
                "STRUCTURAL", "detail", "d".repeat(64), raw, Instant.now(), "OPEN",
                null, null, null, Instant.now().plusSeconds(30 * 86400));
    }

    private static ExtractionCacheEntry cacheEntry(String tenant, UUID contentRef, UUID version,
                                                   UUID generation) {
        return new ExtractionCacheEntry(tenant, version, "cache-" + contentRef, generation,
                "[]", "[]", "extraction-v2", "a".repeat(64), null, null, null, Instant.now());
    }

    private static String sanitize(String value) {
        return value.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.exists(current.resolve("settings.gradle.kts"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("repository root not found");
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
