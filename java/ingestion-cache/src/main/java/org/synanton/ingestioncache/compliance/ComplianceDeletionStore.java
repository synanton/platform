package org.synanton.ingestioncache.compliance;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.synanton.ingestioncache.cache.ExtractionCacheStore;
import org.synanton.ingestioncache.client.IngestionCacheClient;
import org.synanton.ingestioncache.quarantine.QuarantineStore;

/**
 * #845 Phase 2b compliance hard-deletion orchestration.
 *
 * <p>The cascade covers the seven governed record types:
 * generation rows, accepted candidates, quarantined lines, capture directory,
 * extraction cache, retained diagnostic artifacts, and dev-touched provenance.
 * Each step is idempotent and tenant/source-version scoped. A step failure is
 * recorded as a durable partial outcome; re-running the cascade safely retries
 * only the work still present. Normal source deletion uses
 * {@link QuarantineStore.DeletionMode#TOMBSTONE} separately and never invokes
 * this hard-delete path.
 *
 * <p>D5 exception: dev-touched provenance is metadata-only and survives hard
 * deletion; this cascade never deletes or rewrites it.
 */
public final class ComplianceDeletionStore {

    public enum RecordType {
        GENERATION_ROWS,
        ACCEPTED_CANDIDATES,
        QUARANTINE_RECORDS,
        CAPTURE_DIRECTORY,
        EXTRACTION_CACHE,
        DIAGNOSTIC_ARTIFACTS,
        DEV_TOUCHED_PROVENANCE
    }

    public enum StepStatus {
        COMPLETED,
        FAILED,
        RETAINED_BY_D5_EXCEPTION
    }

    public record StepOutcome(RecordType recordType, StepStatus status, int deletedCount,
                              String detail) {
        public StepOutcome {
            Objects.requireNonNull(recordType, "recordType");
            Objects.requireNonNull(status, "status");
            detail = detail == null ? "" : detail;
            if (deletedCount < 0) {
                throw new IllegalArgumentException("deletedCount must be >= 0");
            }
        }
    }

    public record DeletionResult(
        int generations,
        int quarantineRecords,
        int extractionResults,
        int cacheEntries,
        int captureArtifacts,
        boolean captureDirectoryRemoved,
        boolean devTouchedRetained,
        boolean idempotent,
        List<StepOutcome> steps
    ) {
        public DeletionResult {
            steps = List.copyOf(steps);
        }

        public int total() {
            return generations + quarantineRecords + extractionResults + cacheEntries
                + captureArtifacts;
        }

        public int diagnosticArtifacts() {
            return captureArtifacts;
        }

        public String status() {
            if (steps.stream().anyMatch(step -> step.status() == StepStatus.FAILED)) {
                return "PARTIAL";
            }
            return idempotent ? "IDEMPOTENT" : "APPLIED";
        }
    }

    private static final String ALL_SCOPES = String.join("+",
        List.of(RecordType.values()).stream().map(Enum::name).toList());

    private final QuarantineStore quarantine;
    private final IngestionCacheClient cache;
    private final ExtractionCacheStore extractionCache;
    private final CaptureCleanup captureCleanup;
    private final ComplianceDeletionAuditStore audit;

    public ComplianceDeletionStore(QuarantineStore quarantine, IngestionCacheClient cache,
                                   ComplianceDeletionAuditStore audit) {
        this(quarantine, cache, null, null, audit);
    }

    public ComplianceDeletionStore(QuarantineStore quarantine, IngestionCacheClient cache,
                                   ExtractionCacheStore extractionCache,
                                   CaptureCleanup captureCleanup,
                                   ComplianceDeletionAuditStore audit) {
        this.quarantine = Objects.requireNonNull(quarantine, "quarantine");
        this.cache = Objects.requireNonNull(cache, "cache");
        this.extractionCache = extractionCache;
        this.captureCleanup = captureCleanup;
        this.audit = Objects.requireNonNull(audit, "audit");
    }

    public DeletionResult hardDeleteSource(String tenantId, UUID sourceVersionId,
                                           UUID contentRefId, String actor, String reason) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("tenantId is required");
        }
        Objects.requireNonNull(sourceVersionId, "sourceVersionId");
        Objects.requireNonNull(contentRefId, "contentRefId");
        String actorText = actor == null || actor.isBlank() ? "system" : actor;
        String reasonText = reason == null || reason.isBlank() ? "compliance deletion" : reason;

        audit.record(ComplianceDeletionAuditStore.event(tenantId, sourceVersionId,
            "HARD_DELETE_ATTEMPTED", ALL_SCOPES, 0, actorText, reasonText,
            "idempotent retry-safe cascade; devTouchedPolicy=D5_RETAIN_METADATA"));

        List<StepOutcome> steps = new ArrayList<>();
        List<String> failures = new ArrayList<>();

        try {
            QuarantineStore.DeletionCounts counts = quarantine.deleteSourceWithCounts(
                tenantId, sourceVersionId, QuarantineStore.DeletionMode.HARD_DELETE, reasonText);
            steps.add(new StepOutcome(RecordType.GENERATION_ROWS, StepStatus.COMPLETED,
                counts.generations(), "removed generation rows"));
            steps.add(new StepOutcome(RecordType.QUARANTINE_RECORDS, StepStatus.COMPLETED,
                counts.quarantineRecords(), "removed quarantined lines"));
        } catch (RuntimeException failure) {
            failures.add("GENERATION_ROWS/QUARANTINE_RECORDS=" + failure);
            steps.add(new StepOutcome(RecordType.GENERATION_ROWS, StepStatus.FAILED, 0,
                failure.toString()));
            steps.add(new StepOutcome(RecordType.QUARANTINE_RECORDS, StepStatus.FAILED, 0,
                failure.toString()));
        }

        try {
            int deleted = cache.deleteExtractionResultsForVersion(
                tenantId, contentRefId, sourceVersionId);
            steps.add(new StepOutcome(RecordType.ACCEPTED_CANDIDATES, StepStatus.COMPLETED,
                deleted, "removed accepted extraction candidates"));
        } catch (RuntimeException failure) {
            failures.add("ACCEPTED_CANDIDATES=" + failure);
            steps.add(new StepOutcome(RecordType.ACCEPTED_CANDIDATES, StepStatus.FAILED, 0,
                failure.toString()));
        }

        try {
            int deleted = extractionCache == null ? 0
                : extractionCache.deleteForSource(tenantId, sourceVersionId);
            steps.add(new StepOutcome(RecordType.EXTRACTION_CACHE, StepStatus.COMPLETED,
                deleted, extractionCache == null
                    ? "extraction cache store not configured" : "invalidated/deleted cache rows"));
        } catch (RuntimeException failure) {
            failures.add("EXTRACTION_CACHE=" + failure);
            steps.add(new StepOutcome(RecordType.EXTRACTION_CACHE, StepStatus.FAILED, 0,
                failure.toString()));
        }

        try {
            CaptureCleanup.Result capture = captureCleanup == null
                ? new CaptureCleanup.Result(0, false)
                : captureCleanup.deleteCapture(tenantId, sourceVersionId);
            steps.add(new StepOutcome(RecordType.CAPTURE_DIRECTORY, StepStatus.COMPLETED,
                capture.captureDirectoryRemoved() ? 1 : 0,
                capture.captureDirectoryRemoved()
                    ? "removed tenant/source-version capture directory"
                    : "capture directory absent or not configured"));
            steps.add(new StepOutcome(RecordType.DIAGNOSTIC_ARTIFACTS, StepStatus.COMPLETED,
                capture.diagnosticArtifactsDeleted(),
                "removed retained diagnostic capture artifacts"));
        } catch (RuntimeException failure) {
            failures.add("CAPTURE_DIRECTORY/DIAGNOSTIC_ARTIFACTS=" + failure);
            steps.add(new StepOutcome(RecordType.CAPTURE_DIRECTORY, StepStatus.FAILED, 0,
                failure.toString()));
            steps.add(new StepOutcome(RecordType.DIAGNOSTIC_ARTIFACTS, StepStatus.FAILED, 0,
                failure.toString()));
        }

        steps.add(new StepOutcome(RecordType.DEV_TOUCHED_PROVENANCE,
            StepStatus.RETAINED_BY_D5_EXCEPTION, 0,
            "metadata-only dev-touched provenance retained by D5 exception; no content stored"));

        int generations = count(steps, RecordType.GENERATION_ROWS);
        int quarantineRecords = count(steps, RecordType.QUARANTINE_RECORDS);
        int accepted = count(steps, RecordType.ACCEPTED_CANDIDATES);
        int cacheEntries = count(steps, RecordType.EXTRACTION_CACHE);
        int diagnosticArtifacts = count(steps, RecordType.DIAGNOSTIC_ARTIFACTS);
        boolean captureDirectoryRemoved = steps.stream()
            .filter(step -> step.recordType() == RecordType.CAPTURE_DIRECTORY)
            .anyMatch(step -> step.status() == StepStatus.COMPLETED && step.deletedCount() == 1);
        boolean devTouchedRetained = steps.stream()
            .filter(step -> step.recordType() == RecordType.DEV_TOUCHED_PROVENANCE)
            .anyMatch(step -> step.status() == StepStatus.RETAINED_BY_D5_EXCEPTION);
        boolean idempotent = generations == 0 && quarantineRecords == 0 && accepted == 0
            && cacheEntries == 0 && diagnosticArtifacts == 0 && !captureDirectoryRemoved;
        DeletionResult result = new DeletionResult(generations, quarantineRecords, accepted,
            cacheEntries, diagnosticArtifacts, captureDirectoryRemoved, devTouchedRetained,
            idempotent, steps);

        if (!failures.isEmpty()) {
            audit.record(ComplianceDeletionAuditStore.event(tenantId, sourceVersionId,
                "HARD_DELETE_PARTIAL", ALL_SCOPES, result.total(), actorText, reasonText,
                detail(result, "failed=" + String.join(";", failures))));
            throw new ComplianceDeletionException(
                "compliance deletion incomplete; retry the cascade safely: "
                    + String.join(";", failures), result);
        }

        audit.record(ComplianceDeletionAuditStore.event(tenantId, sourceVersionId,
            idempotent ? "HARD_DELETE_IDEMPOTENT" : "HARD_DELETE_APPLIED",
            ALL_SCOPES, result.total(), actorText, reasonText, detail(result, null)));
        return result;
    }

    private static int count(List<StepOutcome> steps, RecordType type) {
        return steps.stream()
            .filter(step -> step.recordType() == type
                && step.status() == StepStatus.COMPLETED)
            .mapToInt(StepOutcome::deletedCount)
            .sum();
    }

    private static String detail(DeletionResult result, String extra) {
        String base = "generations=" + result.generations()
            + ",quarantineRecords=" + result.quarantineRecords()
            + ",acceptedCandidates=" + result.extractionResults()
            + ",cacheEntries=" + result.cacheEntries()
            + ",captureDirectoryRemoved=" + result.captureDirectoryRemoved()
            + ",diagnosticArtifacts=" + result.captureArtifacts()
            + ",devTouched=retained_by_d5_exception";
        return extra == null || extra.isBlank() ? base : base + "," + extra;
    }
}
