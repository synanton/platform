package org.synanton.synflux.experiment;

import java.util.List;

/** Requested configuration versus observed execution, linked to existing Platform records. */
public record ExperimentRunManifest(
        String schemaVersion,
        String runId,
        String authorizationReference,
        Requested requested,
        Observed observed
) {
    public static final String SCHEMA_VERSION = "experiment-factory-run-manifest-v1";

    public ExperimentRunManifest {
        requested = requested == null ? null : new Requested(
                requested.experimentId(), requested.experimentRevision(), requested.definitionSha256(),
                requested.variantId(), requested.pipeline(), List.copyOf(requested.components()),
                requested.fixture(), requested.ontology(), requested.evaluation(), requested.runPolicy());
        observed = observed == null ? null : new Observed(
                observed.startedAt(), observed.completedAt(), observed.overallOutcome(),
                List.copyOf(observed.stages()), List.copyOf(observed.processingRunIds()),
                observed.operationId(), observed.workflowId(), observed.ingestionRunId(),
                observed.evaluation(), List.copyOf(observed.deviations()),
                observed.ontologyBinding(), observed.mentionExtraction(),
                observed.canonicalResolution());
    }

    public record Requested(
            String experimentId,
            int experimentRevision,
            String definitionSha256,
            String variantId,
            ExperimentDefinition.Pipeline pipeline,
            List<ExperimentDefinition.ComponentPin> components,
            ExperimentDefinition.Fixture fixture,
            ExperimentDefinition.Ontology ontology,
            ExperimentDefinition.Evaluation evaluation,
            ExperimentDefinition.RunPolicy runPolicy
    ) {
    }

    public record Observed(
            String startedAt,
            String completedAt,
            ExperimentOutcome overallOutcome,
            List<StageObservation> stages,
            List<String> processingRunIds,
            String operationId,
            String workflowId,
            String ingestionRunId,
            EvaluationReport evaluation,
            List<String> deviations,
            OntologyBindingObservation ontologyBinding,
            MentionExtractionObservation mentionExtraction,
            CanonicalResolutionObservation canonicalResolution
    ) {
        public Observed(
                String startedAt,
                String completedAt,
                ExperimentOutcome overallOutcome,
                List<StageObservation> stages,
                List<String> processingRunIds,
                String operationId,
                String workflowId,
                String ingestionRunId,
                EvaluationReport evaluation,
                List<String> deviations,
                OntologyBindingObservation ontologyBinding,
                CanonicalResolutionObservation canonicalResolution
        ) {
            this(startedAt, completedAt, overallOutcome, stages, processingRunIds,
                    operationId, workflowId, ingestionRunId, evaluation, deviations,
                    ontologyBinding, null, canonicalResolution);
        }

        public Observed(
                String startedAt,
                String completedAt,
                ExperimentOutcome overallOutcome,
                List<StageObservation> stages,
                List<String> processingRunIds,
                String operationId,
                String workflowId,
                String ingestionRunId,
                EvaluationReport evaluation,
                List<String> deviations,
                OntologyBindingObservation ontologyBinding
        ) {
            this(startedAt, completedAt, overallOutcome, stages, processingRunIds,
                    operationId, workflowId, ingestionRunId, evaluation, deviations,
                    ontologyBinding, null, null);
        }

        public Observed(
                String startedAt,
                String completedAt,
                ExperimentOutcome overallOutcome,
                List<StageObservation> stages,
                List<String> processingRunIds,
                String operationId,
                String workflowId,
                String ingestionRunId,
                EvaluationReport evaluation,
                List<String> deviations
        ) {
            this(startedAt, completedAt, overallOutcome, stages, processingRunIds,
                    operationId, workflowId, ingestionRunId, evaluation, deviations,
                    null, null, null);
        }
    }
}
