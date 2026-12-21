package org.synanton.synflux.experiment;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.synanton.extraction.engine.PreEntity;
import org.synanton.ingestioncache.client.IngestionCacheClient;
import org.synanton.ingestioncache.domain.ExtractionResultRow;
import org.synanton.synflux.pipeline.PipelineStage;
import org.synanton.synflux.pipeline.StageContext;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Consumes persisted real mention-extraction/typing outputs and produces validated typed candidates. */
public final class MentionExtractionStage
        implements PipelineStage<MentionExtractionRequest, MentionExtractionReport> {

    public static final String UPSTREAM_MENTION_EXTRACTION_STATUS = "CONSUMED";
    public static final String UPSTREAM_DIAGNOSTIC =
            "UPSTREAM_EXTRACTION_CONSUMER: real mention extraction/typing outputs loaded from persisted extraction results";
    private static final TypeReference<List<PreEntity>> ENTITIES = new TypeReference<>() {};

    private final String stageId;
    private final ExperimentDefinition.ComponentPin pin;
    private final IngestionCacheClient cacheClient;
    private final StageArtifactRecorder artifacts;
    private final ExperimentRunRecorder recorder;
    private final Clock clock;
    private final ObjectMapper mapper = new ObjectMapper();

    public MentionExtractionStage(
            String stageId,
            ExperimentDefinition.ComponentPin pin,
            IngestionCacheClient cacheClient,
            StageArtifactRecorder artifacts,
            ExperimentRunRecorder recorder,
            Clock clock
    ) {
        this.stageId = requireText(stageId, "stageId");
        this.pin = Objects.requireNonNull(pin, "pin");
        this.cacheClient = Objects.requireNonNull(cacheClient, "cacheClient");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.recorder = Objects.requireNonNull(recorder, "recorder");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public String name() {
        return stageId;
    }

    @Override
    public MentionExtractionReport apply(MentionExtractionRequest input, StageContext context) {
        Instant started = clock.instant();
        ArtifactReference inputArtifact = null;
        try {
            inputArtifact = artifacts.store("application/json", ExperimentJson.bytes(input));
            validateRequest(input, context);
            List<ExtractionResultRow> rows = selectRows(input);
            List<TypedMentionCandidate> candidates = new ArrayList<>();
            List<MentionExtractionReport.ChunkProvenance> provenance = new ArrayList<>();
            Set<String> mentionIds = new HashSet<>();
            for (ExtractionResultRow row : rows) {
                provenance.add(new MentionExtractionReport.ChunkProvenance(
                        row.chunkOrdinal(), string(row.extractedAt()), row.promptVersion(),
                        row.promptCompiledDigest(), row.promptRenderedDigest(),
                        row.schemaVersion(), row.schemaDigest(), row.finishReason(),
                        row.gatewayRequestId(), row.gatewayExecutionId()));
                List<PreEntity> entities = parseEntities(row);
                for (PreEntity entity : entities) {
                    validateEntity(row, entity);
                    if (!mentionIds.add(entity.mentionId())) {
                        throw invalid("Duplicate mentionId in extraction results: " + entity.mentionId());
                    }
                    candidates.add(new TypedMentionCandidate(
                            entity.mentionId(), entity.surfaceForm(), entity.proposedType(),
                            input.contentRefId().toString(), input.sourceVersionId().toString(),
                            row.chunkOrdinal(), entity.charStart(), entity.charEnd(),
                            entity.context(), input.extractionGeneration().toString()));
                }
            }
            MentionExtractionReport report = new MentionExtractionReport(
                    MentionExtractionReport.SCHEMA_VERSION,
                    input.tenantId(),
                    input.contentRefId().toString(),
                    input.sourceVersionId().toString(),
                    input.extractionGeneration().toString(),
                    rows.size(),
                    candidates.size(),
                    candidates,
                    provenance,
                    List.of(UPSTREAM_DIAGNOSTIC));
            ArtifactReference output = artifacts.store("application/json", ExperimentJson.bytes(report));
            recorder.record(new StageObservation(
                    stageId, pin.componentId(), pin.version(), pin.contractVersion(), 1,
                    ExperimentOutcome.SUCCEEDED, inputArtifact, output, "", "", "", "",
                    started.toString(), clock.instant().toString(), UPSTREAM_DIAGNOSTIC));
            recorder.recordMentionExtraction(
                    MentionExtractionObservation.from(stageId, report, output));
            return report;
        } catch (RuntimeException failure) {
            recorder.clearMentionExtraction();
            recorder.clearCanonicalResolution();
            recorder.record(new StageObservation(
                    stageId, pin.componentId(), pin.version(), pin.contractVersion(), 1,
                    ExperimentOutcome.FAILED, inputArtifact, null, "", "", "", "",
                    started.toString(), clock.instant().toString(),
                    failure.getClass().getSimpleName() + ": " + failure.getMessage()));
            throw failure;
        }
    }

    private void validateRequest(MentionExtractionRequest input, StageContext context) {
        if (input == null) {
            throw invalid("Mention extraction input is missing");
        }
        String contextTenant = context == null ? null : context.tenant();
        if (blank(contextTenant) || blank(input.tenantId())
                || !contextTenant.equals(input.tenantId())) {
            throw invalid("Mention extraction tenant does not match the stage context tenant");
        }
        if (input.contentRefId() == null || input.sourceVersionId() == null
                || input.extractionGeneration() == null) {
            throw invalid("Mention extraction request is missing contentRefId, sourceVersionId or extractionGeneration");
        }
        if (input.expectedChunkCount() < 1) {
            throw invalid("Mention extraction request is missing a valid expectedChunkCount");
        }
    }

    private List<ExtractionResultRow> selectRows(MentionExtractionRequest input) {
        List<ExtractionResultRow> rows = cacheClient.listExtractionResults(
                input.tenantId(), input.contentRefId());
        if (rows == null || rows.isEmpty()) {
            throw invalid("No persisted mention extraction results found for source version");
        }
        List<ExtractionResultRow> matched = new ArrayList<>();
        for (ExtractionResultRow row : rows) {
            if (row == null) {
                throw invalid("Persisted extraction results contain a null row");
            }
            if (!input.tenantId().equals(row.tenantId())
                    || !input.contentRefId().equals(row.contentRefId())
                    || !input.sourceVersionId().equals(row.sourceVersionId())
                    || !input.extractionGeneration().equals(row.extractionGeneration())) {
                throw invalid("Persisted extraction results do not match pinned source version or extraction generation");
            }
            if (row.chunkOrdinal() < 0) {
                throw invalid("Persisted extraction result has a negative chunkOrdinal");
            }
            if (row.chunkOrdinal() >= input.expectedChunkCount()) {
                throw invalid("Persisted extraction result chunkOrdinal is outside expected range");
            }
            matched.add(row);
        }
        matched.sort(Comparator.comparingInt(ExtractionResultRow::chunkOrdinal));
        Set<Integer> ordinals = new HashSet<>();
        for (ExtractionResultRow row : matched) {
            if (!ordinals.add(row.chunkOrdinal())) {
                throw invalid("Persisted extraction results contain duplicate chunkOrdinal "
                        + row.chunkOrdinal());
            }
        }
        if (matched.size() != input.expectedChunkCount()) {
            throw invalid("Persisted extraction results do not cover all expected chunks: expected "
                    + input.expectedChunkCount() + ", found " + matched.size());
        }
        return matched;
    }

    private List<PreEntity> parseEntities(ExtractionResultRow row) {
        if (blank(row.entitiesJson())) {
            throw invalid("Malformed entities JSON for chunk " + row.chunkOrdinal() + ": missing payload");
        }
        try {
            List<PreEntity> entities = mapper.readValue(row.entitiesJson(), ENTITIES);
            if (entities == null) {
                throw invalid("Malformed entities JSON for chunk " + row.chunkOrdinal()
                        + ": payload is null");
            }
            return entities;
        } catch (IllegalStateException failure) {
            throw failure;
        } catch (Exception failure) {
            throw invalid("Malformed entities JSON for chunk " + row.chunkOrdinal());
        }
    }

    private void validateEntity(ExtractionResultRow row, PreEntity entity) {
        if (entity == null) {
            throw invalid("Malformed extraction result: null mention in chunk " + row.chunkOrdinal());
        }
        if (blank(entity.mentionId())) {
            throw invalid("Malformed extraction result: blank mentionId in chunk " + row.chunkOrdinal());
        }
        if (blank(entity.surfaceForm())) {
            throw invalid("Malformed extraction result: blank surfaceForm for " + entity.mentionId());
        }
        if (blank(entity.proposedType())) {
            throw invalid("Malformed extraction result: blank proposedType for " + entity.mentionId());
        }
        if (entity.charStart() < 0 || entity.charEnd() <= entity.charStart()) {
            throw invalid("Malformed extraction result: invalid offsets for " + entity.mentionId());
        }
        if (blank(entity.context())) {
            throw invalid("Malformed extraction result: blank context for " + entity.mentionId());
        }
    }

    private static String string(Instant value) {
        return value == null ? null : value.toString();
    }

    private static IllegalStateException invalid(String message) {
        return new IllegalStateException(message);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String requireText(String value, String label) {
        if (blank(value)) {
            throw new IllegalArgumentException(label + " must not be blank");
        }
        return value;
    }
}
