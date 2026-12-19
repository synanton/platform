package org.synanton.ingestioncache.compliance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.datastax.oss.driver.api.core.CqlSession;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.synanton.ingestioncache.CassandraTestSupport;
import org.synanton.ingestioncache.cache.ExtractionCacheEntry;
import org.synanton.ingestioncache.cache.ExtractionCacheStore;
import org.synanton.ingestioncache.client.IngestionCacheClient;
import org.synanton.ingestioncache.quarantine.QuarantineGeneration;
import org.synanton.ingestioncache.quarantine.QuarantineRecord;
import org.synanton.ingestioncache.quarantine.QuarantineStore;

class ComplianceDeletionStoreTest {

    private static CqlSession session;
    private static QuarantineStore quarantine;
    private static IngestionCacheClient cache;
    private static ComplianceDeletionAuditStore audit;
    private static ComplianceDeletionStore deletion;

    @BeforeAll
    static void startCassandra() {
        session = CassandraTestSupport.session();
        CassandraTestSupport.reset();
        quarantine = new QuarantineStore(session);
        cache = new IngestionCacheClient(session);
        audit = new ComplianceDeletionAuditStore(session);
        deletion = new ComplianceDeletionStore(quarantine, cache, audit);
    }

    @Test
    void hardDeleteRemovesOnlyTargetVersionAndCoversAllSevenRecordTypes() {
        String tenant = tenant();
        String otherTenant = tenant();
        UUID contentRef = UUID.randomUUID();
        UUID targetVersion = UUID.randomUUID();
        UUID siblingVersion = UUID.randomUUID();
        UUID targetGeneration = UUID.randomUUID();
        UUID siblingGeneration = UUID.randomUUID();

        quarantine.createGeneration(generation(tenant, targetVersion, targetGeneration));
        quarantine.createGeneration(generation(tenant, siblingVersion, siblingGeneration));
        quarantine.append(record(tenant, targetVersion, targetGeneration, 0, "target"));
        quarantine.append(record(tenant, siblingVersion, siblingGeneration, 0, "sibling"));
        cache.upsertExtractionResult(tenant, contentRef, 0, targetVersion, "[]", "[]", Instant.now());
        cache.upsertExtractionResult(tenant, contentRef, 1, siblingVersion, "[]", "[]", Instant.now());
        cache.upsertExtractionResult(otherTenant, contentRef, 0, targetVersion, "[]", "[]",
                Instant.now());

        ComplianceDeletionStore.DeletionResult result = deletion.hardDeleteSource(
                tenant, targetVersion, contentRef, "reviewer", "hard delete");

        assertThat(result.generations()).isEqualTo(1);
        assertThat(result.quarantineRecords()).isEqualTo(1);
        assertThat(result.extractionResults()).isEqualTo(1);
        assertThat(result.cacheEntries()).isZero();
        assertThat(result.captureArtifacts()).isZero();
        assertThat(result.devTouchedRetained()).isTrue();
        assertThat(result.idempotent()).isFalse();
        assertThat(result.status()).isEqualTo("APPLIED");
        assertThat(result.steps()).extracting(ComplianceDeletionStore.StepOutcome::recordType)
                .containsExactlyInAnyOrder(ComplianceDeletionStore.RecordType.values());
        assertThat(result.steps()).filteredOn(step ->
                        step.recordType() == ComplianceDeletionStore.RecordType.DEV_TOUCHED_PROVENANCE)
                .singleElement().satisfies(step -> {
                    assertThat(step.status())
                        .isEqualTo(ComplianceDeletionStore.StepStatus.RETAINED_BY_D5_EXCEPTION);
                    assertThat(step.deletedCount()).isZero();
                });

        assertThat(quarantine.generations(tenant, targetVersion)).isEmpty();
        assertThat(quarantine.records(tenant, targetVersion)).isEmpty();
        assertThat(quarantine.currentGeneration(tenant, targetVersion)).isEmpty();
        assertThat(quarantine.generations(tenant, siblingVersion)).hasSize(1);
        assertThat(quarantine.records(tenant, siblingVersion)).hasSize(1);
        assertThat(cache.listExtractionResults(tenant, contentRef)).hasSize(1);
        assertThat(cache.listExtractionResults(tenant, contentRef).getFirst().sourceVersionId())
                .isEqualTo(siblingVersion);
        assertThat(cache.listExtractionResults(otherTenant, contentRef)).hasSize(1);

        List<ComplianceDeletionEvent> events = audit.events(tenant, targetVersion);
        assertThat(events).extracting(ComplianceDeletionEvent::eventType)
                .contains("HARD_DELETE_ATTEMPTED", "HARD_DELETE_APPLIED");
        assertThat(events).filteredOn(event -> event.eventType().equals("HARD_DELETE_APPLIED"))
                .singleElement().satisfies(event -> {
                    assertThat(event.deletedCount()).isEqualTo(3);
                    assertThat(event.recordScope()).contains(
                        "GENERATION_ROWS", "ACCEPTED_CANDIDATES", "QUARANTINE_RECORDS",
                        "CAPTURE_DIRECTORY", "EXTRACTION_CACHE", "DIAGNOSTIC_ARTIFACTS",
                        "DEV_TOUCHED_PROVENANCE");
                    assertThat(event.detail())
                        .contains("generations=1", "quarantineRecords=1",
                            "acceptedCandidates=1", "devTouched=retained_by_d5_exception");
                });
    }

    @Test
    void retryIsIdempotentAndAuditedWithoutContradictoryState() {
        String tenant = tenant();
        UUID contentRef = UUID.randomUUID();
        UUID sourceVersion = UUID.randomUUID();
        UUID generation = UUID.randomUUID();
        quarantine.createGeneration(generation(tenant, sourceVersion, generation));
        quarantine.append(record(tenant, sourceVersion, generation, 0, "bad line"));
        cache.upsertExtractionResult(tenant, contentRef, 0, sourceVersion, "[]", "[]",
                Instant.now());

        ComplianceDeletionStore.DeletionResult first = deletion.hardDeleteSource(
                tenant, sourceVersion, contentRef, "reviewer", "first");
        ComplianceDeletionStore.DeletionResult retry = deletion.hardDeleteSource(
                tenant, sourceVersion, contentRef, "reviewer", "retry");

        assertThat(first.idempotent()).isFalse();
        assertThat(retry.idempotent()).isTrue();
        assertThat(retry.total()).isZero();
        assertThat(retry.devTouchedRetained()).isTrue();
        assertThat(audit.events(tenant, sourceVersion)).extracting(
                        ComplianceDeletionEvent::eventType)
                .contains("HARD_DELETE_ATTEMPTED", "HARD_DELETE_APPLIED",
                    "HARD_DELETE_IDEMPOTENT");
    }

    @Test
    void cascadeDeletesCacheAndCaptureArtifactsWithoutTouchingSiblings() {
        String tenant = tenant();
        String otherTenant = tenant();
        UUID contentRef = UUID.randomUUID();
        UUID targetVersion = UUID.randomUUID();
        UUID siblingVersion = UUID.randomUUID();
        UUID targetGeneration = UUID.randomUUID();
        quarantine.createGeneration(generation(tenant, targetVersion, targetGeneration));
        quarantine.createGeneration(generation(tenant, siblingVersion, UUID.randomUUID()));
        quarantine.promote(tenant, targetVersion, targetGeneration, "reviewer", "promote");
        ExtractionCacheStore cacheStore = new ExtractionCacheStore(session);
        cacheStore.put(new ExtractionCacheEntry(tenant, targetVersion, "target-key",
                targetGeneration, "[]", "[]", "extraction-v2", "a".repeat(64), null,
                null, null, Instant.now()));
        cacheStore.put(new ExtractionCacheEntry(tenant, siblingVersion, "sibling-key",
                UUID.randomUUID(), "[]", "[]", "extraction-v2", "a".repeat(64), null,
                null, null, Instant.now()));
        cacheStore.put(new ExtractionCacheEntry(otherTenant, targetVersion, "other-key",
                UUID.randomUUID(), "[]", "[]", "extraction-v2", "a".repeat(64), null,
                null, null, Instant.now()));
        AtomicInteger captureCalls = new AtomicInteger();
        ComplianceDeletionStore cascade = new ComplianceDeletionStore(quarantine, cache,
                cacheStore, (captureTenant, captureVersion) -> {
                    assertThat(captureTenant).isEqualTo(tenant);
                    assertThat(captureVersion).isEqualTo(targetVersion);
                    captureCalls.incrementAndGet();
                    return new CaptureCleanup.Result(2, true);
                }, audit);

        ComplianceDeletionStore.DeletionResult result = cascade.hardDeleteSource(
                tenant, targetVersion, contentRef, "reviewer", "hard delete");

        assertThat(result.generations()).isEqualTo(1);
        assertThat(result.cacheEntries()).isEqualTo(1);
        assertThat(result.captureArtifacts()).isEqualTo(2);
        assertThat(result.captureDirectoryRemoved()).isTrue();
        assertThat(result.devTouchedRetained()).isTrue();
        assertThat(result.idempotent()).isFalse();
        assertThat(captureCalls).hasValue(1);
        assertThat(cacheStore.get(tenant, targetVersion, "target-key")).isEmpty();
        assertThat(cacheStore.get(tenant, siblingVersion, "sibling-key")).isPresent();
        assertThat(cacheStore.get(otherTenant, targetVersion, "other-key")).isPresent();
        assertThat(quarantine.generations(tenant, siblingVersion)).hasSize(1);
        assertThat(audit.events(tenant, targetVersion)).filteredOn(
                        event -> event.eventType().equals("HARD_DELETE_APPLIED"))
                .singleElement().satisfies(event -> {
                    assertThat(event.recordScope()).contains(
                        "EXTRACTION_CACHE", "CAPTURE_DIRECTORY", "DIAGNOSTIC_ARTIFACTS");
                    assertThat(event.detail()).contains("cacheEntries=1",
                        "captureDirectoryRemoved=true", "diagnosticArtifacts=2",
                        "devTouched=retained_by_d5_exception");
                });
    }

    @Test
    void partialFailureIsAuditedAndRetryCompletesWithoutTouchingSiblings() {
        String tenant = tenant();
        String otherTenant = tenant();
        UUID contentRef = UUID.randomUUID();
        UUID targetVersion = UUID.randomUUID();
        UUID siblingVersion = UUID.randomUUID();
        UUID targetGeneration = UUID.randomUUID();
        quarantine.createGeneration(generation(tenant, targetVersion, targetGeneration));
        quarantine.createGeneration(generation(tenant, siblingVersion, UUID.randomUUID()));
        quarantine.append(record(tenant, targetVersion, targetGeneration, 0, "target"));
        quarantine.append(record(tenant, siblingVersion, UUID.randomUUID(), 0, "sibling"));
        cache.upsertExtractionResult(tenant, contentRef, 0, targetVersion, "[]", "[]",
                Instant.now());
        cache.upsertExtractionResult(tenant, contentRef, 1, siblingVersion, "[]", "[]",
                Instant.now());
        ExtractionCacheStore cacheStore = new ExtractionCacheStore(session);
        cacheStore.put(new ExtractionCacheEntry(tenant, targetVersion, "target-key",
                targetGeneration, "[]", "[]", "extraction-v2", "a".repeat(64), null,
                null, null, Instant.now()));
        cacheStore.put(new ExtractionCacheEntry(tenant, siblingVersion, "sibling-key",
                UUID.randomUUID(), "[]", "[]", "extraction-v2", "a".repeat(64), null,
                null, null, Instant.now()));
        cacheStore.put(new ExtractionCacheEntry(otherTenant, targetVersion, "other-key",
                UUID.randomUUID(), "[]", "[]", "extraction-v2", "a".repeat(64), null,
                null, null, Instant.now()));
        AtomicInteger attempts = new AtomicInteger();
        ComplianceDeletionStore cascade = new ComplianceDeletionStore(quarantine, cache,
                cacheStore, (captureTenant, captureVersion) -> {
                    if (attempts.incrementAndGet() == 1) {
                        throw new IllegalStateException("capture cleanup unavailable");
                    }
                    if (attempts.get() == 2) {
                        return new CaptureCleanup.Result(2, true);
                    }
                    return new CaptureCleanup.Result(0, false);
                }, audit);

        assertThatThrownBy(() -> cascade.hardDeleteSource(
                tenant, targetVersion, contentRef, "reviewer", "partial"))
                .isInstanceOfSatisfying(ComplianceDeletionException.class, partial -> {
                    ComplianceDeletionStore.DeletionResult result = partial.result();
                    assertThat(result.status()).isEqualTo("PARTIAL");
                    assertThat(result.generations()).isEqualTo(1);
                    assertThat(result.quarantineRecords()).isEqualTo(1);
                    assertThat(result.extractionResults()).isEqualTo(1);
                    assertThat(result.cacheEntries()).isEqualTo(1);
                    assertThat(result.captureArtifacts()).isZero();
                    assertThat(result.captureDirectoryRemoved()).isFalse();
                    assertThat(result.steps()).filteredOn(step ->
                            step.status() == ComplianceDeletionStore.StepStatus.FAILED)
                        .extracting(ComplianceDeletionStore.StepOutcome::recordType)
                        .containsExactly(
                            ComplianceDeletionStore.RecordType.CAPTURE_DIRECTORY,
                            ComplianceDeletionStore.RecordType.DIAGNOSTIC_ARTIFACTS);
                });
        assertThat(quarantine.records(tenant, targetVersion)).isEmpty();
        assertThat(quarantine.records(tenant, siblingVersion)).hasSize(1);
        assertThat(cache.listExtractionResults(tenant, contentRef)).hasSize(1);
        assertThat(cache.listExtractionResults(tenant, contentRef).getFirst().sourceVersionId())
                .isEqualTo(siblingVersion);
        assertThat(cacheStore.get(tenant, targetVersion, "target-key")).isEmpty();
        assertThat(cacheStore.get(tenant, siblingVersion, "sibling-key")).isPresent();
        assertThat(cacheStore.get(otherTenant, targetVersion, "other-key")).isPresent();
        assertThat(audit.events(tenant, targetVersion)).extracting(
                        ComplianceDeletionEvent::eventType)
                .contains("HARD_DELETE_ATTEMPTED", "HARD_DELETE_PARTIAL");

        ComplianceDeletionStore.DeletionResult retry = cascade.hardDeleteSource(
                tenant, targetVersion, contentRef, "reviewer", "retry");
        assertThat(retry.status()).isEqualTo("APPLIED");
        assertThat(retry.diagnosticArtifacts()).isEqualTo(2);
        assertThat(retry.captureDirectoryRemoved()).isTrue();
        assertThat(retry.idempotent()).isFalse();
        assertThat(retry.devTouchedRetained()).isTrue();
        assertThat(retry.total()).isEqualTo(2);
        assertThat(audit.events(tenant, targetVersion)).extracting(
                        ComplianceDeletionEvent::eventType)
                .contains("HARD_DELETE_PARTIAL", "HARD_DELETE_APPLIED");
        assertThat(quarantine.generations(tenant, siblingVersion)).hasSize(1);
        assertThat(cacheStore.get(tenant, siblingVersion, "sibling-key")).isPresent();
        assertThat(cacheStore.get(otherTenant, targetVersion, "other-key")).isPresent();

        ComplianceDeletionStore.DeletionResult finalRetry = cascade.hardDeleteSource(
                tenant, targetVersion, contentRef, "reviewer", "final");
        assertThat(finalRetry.idempotent()).isTrue();
        assertThat(finalRetry.total()).isZero();
        assertThat(finalRetry.devTouchedRetained()).isTrue();
    }

    @Test
    void normalTombstoneRemainsDistinctFromComplianceHardDeletion() {
        String tenant = tenant();
        UUID sourceVersion = UUID.randomUUID();
        UUID generation = UUID.randomUUID();
        quarantine.createGeneration(generation(tenant, sourceVersion, generation));
        quarantine.append(record(tenant, sourceVersion, generation, 0, "retained raw line"));

        int affected = quarantine.deleteSource(tenant, sourceVersion,
                QuarantineStore.DeletionMode.TOMBSTONE, "normal source deletion");

        assertThat(affected).isEqualTo(1);
        assertThat(quarantine.generations(tenant, sourceVersion)).hasSize(1);
        assertThat(quarantine.records(tenant, sourceVersion)).hasSize(1);
        assertThat(quarantine.generations(tenant, sourceVersion).getFirst().deletionMode())
                .isEqualTo("TOMBSTONE");

        ComplianceDeletionStore.DeletionResult hard = deletion.hardDeleteSource(
                tenant, sourceVersion, UUID.randomUUID(), "compliance", "hard delete");
        assertThat(hard.generations()).isEqualTo(1);
        assertThat(hard.quarantineRecords()).isEqualTo(1);
        assertThat(quarantine.generations(tenant, sourceVersion)).isEmpty();
        assertThat(quarantine.records(tenant, sourceVersion)).isEmpty();
    }

    private static QuarantineGeneration generation(String tenant, UUID sourceVersion,
                                                   UUID generation) {
        return QuarantineGeneration.staged(tenant, sourceVersion, generation, "doc",
                "extraction-v2", "a".repeat(64), "c".repeat(64), "qwen3-8b-fp8", "rev",
                Instant.now(), UUID.randomUUID());
    }

    private static QuarantineRecord record(String tenant, UUID sourceVersion, UUID generation,
                                          int line, String raw) {
        return new QuarantineRecord(tenant, sourceVersion, generation, 0, line,
                "MALFORMED_LINE", "parse", "detail", "d".repeat(64), raw, Instant.now(),
                "QUARANTINED", null, null, null, null);
    }

    private static String tenant() {
        return "tenant-" + UUID.randomUUID();
    }
}
