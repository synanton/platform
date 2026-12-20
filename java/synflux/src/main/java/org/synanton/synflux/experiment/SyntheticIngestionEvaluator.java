package org.synanton.synflux.experiment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Minimal v0 evaluator adapter over the frozen #936 gold manifest and the observed
 * chunk artifact. It compares structural section paths, heading levels and offset
 * validity; it does not redefine the full #936 mention/typing/evidence scoring.
 */
public final class SyntheticIngestionEvaluator {

    private static final ObjectMapper PLAIN_MAPPER = new ObjectMapper();

    private final ExperimentDefinition.Evaluation evaluation;
    private final List<ExperimentDefinition.DeferredStage> deferredStages;

    public SyntheticIngestionEvaluator(ExperimentDefinition definition) {
        this.evaluation = definition.evaluation();
        this.deferredStages = definition.deferredStages();
    }

    public EvaluationReport evaluate(byte[] goldBytes, byte[] chunkArtifactBytes) {
        JsonNode gold = parseGold(goldBytes);
        Map<String, JsonNode> goldChunks = new LinkedHashMap<>();
        for (JsonNode chunk : gold.path("chunks")) {
            goldChunks.put(chunk.path("sectionPath").asText(), chunk);
        }
        List<ChunkArtifactCodec.ChunkArtifact> generated = ChunkArtifactCodec.decode(chunkArtifactBytes);
        Map<String, ChunkArtifactCodec.ChunkArtifact> generatedByPath = new LinkedHashMap<>();
        List<ChunkArtifactCodec.ChunkArtifact> duplicates = new ArrayList<>();
        for (ChunkArtifactCodec.ChunkArtifact chunk : generated) {
            if (generatedByPath.putIfAbsent(chunk.sectionPath(), chunk) != null) {
                duplicates.add(chunk);
            }
        }

        List<String> missing = new ArrayList<>();
        List<String> headingMismatches = new ArrayList<>();
        Set<String> unexpected = new LinkedHashSet<>(generatedByPath.keySet());
        unexpected.removeAll(goldChunks.keySet());
        int offsetValid = 0;
        int offsetInvalid = 0;
        for (Map.Entry<String, JsonNode> entry : goldChunks.entrySet()) {
            ChunkArtifactCodec.ChunkArtifact actual = generatedByPath.get(entry.getKey());
            if (actual == null) {
                missing.add(entry.getKey());
                continue;
            }
            if (actual.headingLevel() != entry.getValue().path("headingLevel").asInt()) {
                headingMismatches.add(entry.getKey());
            }
        }
        for (ChunkArtifactCodec.ChunkArtifact chunk : generated) {
            boolean valid = chunk.documentOffsetStart() >= 0
                    && chunk.documentOffsetEnd() > chunk.documentOffsetStart()
                    && !chunk.content().isEmpty();
            if (valid) {
                offsetValid++;
            } else {
                offsetInvalid++;
            }
        }
        int matched = goldChunks.size() - missing.size();
        Map<String, Object> chunkMetrics = new LinkedHashMap<>();
        chunkMetrics.put("gold_chunk_count", goldChunks.size());
        chunkMetrics.put("generated_chunk_count", generated.size());
        chunkMetrics.put("matched_section_path_count", matched);
        chunkMetrics.put("missing_section_path_count", missing.size());
        chunkMetrics.put("unexpected_section_path_count", unexpected.size());
        chunkMetrics.put("duplicate_section_path_count", duplicates.size());
        chunkMetrics.put("heading_level_mismatch_count", headingMismatches.size());
        chunkMetrics.put("offset_valid_count", offsetValid);
        chunkMetrics.put("offset_invalid_count", offsetInvalid);
        chunkMetrics.put("missing_section_paths", List.copyOf(missing));
        chunkMetrics.put("unexpected_section_paths", List.copyOf(unexpected));
        chunkMetrics.put("heading_level_mismatches", List.copyOf(headingMismatches));

        boolean chunkingPassed = missing.isEmpty() && unexpected.isEmpty() && duplicates.isEmpty()
                && headingMismatches.isEmpty() && offsetInvalid == 0;
        String chunkingStatus = chunkingPassed ? "PASS" : "FAIL";
        String overallStatus = !chunkingPassed ? "FAIL"
                : deferredStages.isEmpty() ? "PASS" : "PARTIAL";
        String interpretation;
        if (!chunkingPassed) {
            interpretation = "Observed chunks do not satisfy the frozen gold section/hierarchy checks.";
        } else if (deferredStages.isEmpty()) {
            interpretation = "Observed chunks match the frozen gold section/hierarchy checks.";
        } else {
            interpretation = "Wired structural/chunk stages match the frozen gold checks; "
                    + "deferred stages remain explicit and unscored.";
        }

        Map<String, EvaluationReport.StageEvaluation> stageResults = new LinkedHashMap<>();
        stageResults.put("structural-chunking", new EvaluationReport.StageEvaluation(
                chunkingStatus, Map.copyOf(chunkMetrics),
                chunkingPassed ? "section paths, heading levels and offsets valid"
                        : "chunk observations differ from frozen gold or contain invalid offsets"));
        for (ExperimentDefinition.DeferredStage deferred : deferredStages) {
            stageResults.put(deferred.stageId(), new EvaluationReport.StageEvaluation(
                    "SKIPPED", Map.of("owner_issue", deferred.ownerIssue()), deferred.reason()));
        }
        Map<String, Object> metrics = new LinkedHashMap<>(chunkMetrics);
        metrics.put("wired_stage_count", 4);
        metrics.put("deferred_stage_count", deferredStages.size());
        return new EvaluationReport(
                evaluation.planId(),
                evaluation.evaluatorVersion(),
                evaluation.metricDefinitionVersion(),
                overallStatus,
                Map.copyOf(metrics),
                Map.copyOf(stageResults),
                interpretation);
    }

    private static JsonNode parseGold(byte[] goldBytes) {
        try {
            return PLAIN_MAPPER.readTree(goldBytes);
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("cannot parse frozen gold manifest", e);
        }
    }
}
