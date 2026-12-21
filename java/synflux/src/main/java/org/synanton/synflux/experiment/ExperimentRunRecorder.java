package org.synanton.synflux.experiment;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Collects stage observations and materializes the requested/observed experiment manifest. */
public final class ExperimentRunRecorder {

    private final ExperimentDefinition definition;
    private final String definitionSha256;
    private final String variantId;
    private final String runId;
    private final String authorizationReference;
    private final String startedAt;
    private final List<ExperimentDefinition.ComponentPin> resolvedComponents;
    private final List<StageObservation> observations = new ArrayList<>();
    private OntologyBindingObservation ontologyBinding;
    private MentionExtractionObservation mentionExtraction;
    private CanonicalResolutionObservation canonicalResolution;
    private boolean deferredRecorded;

    public ExperimentRunRecorder(
            ExperimentDefinitionLoader.LoadedExperiment loaded,
            String variantId,
            String runId,
            String authorizationReference,
            Clock clock) {
        Objects.requireNonNull(loaded);
        this.definition = loaded.definition();
        this.definitionSha256 = loaded.definitionSha256();
        this.variantId = requireText(variantId, "variantId");
        this.runId = requireText(runId, "runId");
        this.authorizationReference = requireText(authorizationReference, "authorizationReference");
        Objects.requireNonNull(clock);
        this.startedAt = clock.instant().toString();
        Map<String, ExperimentDefinition.ComponentPin> pins = loaded.pinsForVariant(variantId);
        this.resolvedComponents = definition.pipeline().stages().stream()
                .map(stage -> Objects.requireNonNull(pins.get(stage),
                        () -> "missing resolved component pin for stage " + stage))
                .toList();
    }

    public void record(StageObservation observation) {
        observations.add(Objects.requireNonNull(observation));
    }

    public void recordOntologyBinding(OntologyBindingObservation observation) {
        this.ontologyBinding = Objects.requireNonNull(observation);
    }

    public void recordMentionExtraction(MentionExtractionObservation observation) {
        this.mentionExtraction = Objects.requireNonNull(observation);
    }

    public void clearMentionExtraction() {
        this.mentionExtraction = null;
    }

    public void recordCanonicalResolution(CanonicalResolutionObservation observation) {
        this.canonicalResolution = Objects.requireNonNull(observation);
    }

    public void clearCanonicalResolution() {
        this.canonicalResolution = null;
    }

    public void recordDeferredStages() {
        if (deferredRecorded) {
            return;
        }
        deferredRecorded = true;
        for (ExperimentDefinition.DeferredStage deferred : definition.deferredStages()) {
            observations.add(new StageObservation(
                    deferred.stageId(), "not-wired", "n/a", "deferred", 0,
                    ExperimentOutcome.SKIPPED, null, null,
                    "", "", "", "",
                    startedAt, startedAt,
                    "NOT_RUN: " + deferred.reason() + " (owner " + deferred.ownerIssue() + ")"));
        }
    }

    public List<ExperimentDefinition.ComponentPin> resolvedComponents() {
        return resolvedComponents;
    }

    public ExperimentRunManifest build(
            String completedAt,
            String operationId,
            String workflowId,
            String ingestionRunId,
            EvaluationReport evaluation,
            List<String> processingRunIds,
            List<String> deviations) {
        Objects.requireNonNull(evaluation, "evaluation");
        if (!deferredRecorded) {
            recordDeferredStages();
        }
        ExperimentOutcome overall = overallOutcome(evaluation);
        return new ExperimentRunManifest(
                ExperimentRunManifest.SCHEMA_VERSION,
                runId,
                authorizationReference,
                new ExperimentRunManifest.Requested(
                        definition.experimentId(),
                        definition.revision(),
                        definitionSha256,
                        variantId,
                        definition.pipeline(),
                        resolvedComponents,
                        definition.fixture(),
                        definition.ontology(),
                        definition.evaluation(),
                        definition.runPolicy()),
                new ExperimentRunManifest.Observed(
                        startedAt,
                        requireText(completedAt, "completedAt"),
                        overall,
                        observations,
                        List.copyOf(processingRunIds),
                        nullToEmpty(operationId),
                        nullToEmpty(workflowId),
                        nullToEmpty(ingestionRunId),
                        evaluation,
                        deviations == null ? List.of() : List.copyOf(deviations),
                        ontologyBinding, mentionExtraction, canonicalResolution));
    }

    private ExperimentOutcome overallOutcome(EvaluationReport evaluation) {
        boolean failed = false;
        boolean succeeded = true;
        for (StageObservation observation : observations) {
            if (observation.outcome() == ExperimentOutcome.FAILED
                    || observation.outcome() == ExperimentOutcome.CANCELLED) {
                failed = true;
            }
            if (observation.outcome() != ExperimentOutcome.SUCCEEDED) {
                succeeded = false;
            }
        }
        if (failed) {
            return ExperimentOutcome.FAILED;
        }
        if (!succeeded || !"PASS".equals(evaluation.status())) {
            return ExperimentOutcome.PARTIAL;
        }
        return ExperimentOutcome.SUCCEEDED;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " must not be blank");
        }
        return value;
    }
}
