package org.synanton.synflux.experiment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/** Versioned, pinned definition for the first Experiment Factory reference slice. */
@JsonIgnoreProperties(ignoreUnknown = false)
public record ExperimentDefinition(
        String schemaVersion,
        String experimentId,
        int revision,
        String question,
        Fixture fixture,
        Ontology ontology,
        Evaluation evaluation,
        RunPolicy runPolicy,
        Pipeline pipeline,
        List<ComponentPin> components,
        List<Variant> variants,
        List<DeferredStage> deferredStages
) {
    public static final String SCHEMA_VERSION = "experiment-factory-v1";

    public ExperimentDefinition {
        components = List.copyOf(components);
        variants = List.copyOf(variants);
        deferredStages = List.copyOf(deferredStages);
        pipeline = pipeline == null ? null : new Pipeline(
                pipeline.pipelineId(), pipeline.revision(), List.copyOf(pipeline.stages()));
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record Fixture(
            String fixtureVersion,
            String sourcePath,
            String sourceSha256,
            String goldPath,
            String goldSha256
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record Ontology(String ontologyId, String releaseId, String releaseDigest) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record Evaluation(String planId, String evaluatorVersion, String metricDefinitionVersion) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record RunPolicy(
            String extractionProvider,
            boolean graphEnabled,
            boolean captureEnabled,
            boolean hostedCallsAllowed,
            boolean trainingAllowed,
            boolean sealedTestAllowed
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record Pipeline(String pipelineId, int revision, List<String> stages) {
        public Pipeline {
            stages = List.copyOf(stages);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record ComponentPin(
            String stageId,
            String componentId,
            String version,
            String contractVersion,
            String implementation
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record Variant(String variantId, List<ComponentOverride> overrides) {
        public Variant {
            overrides = overrides == null ? List.of() : List.copyOf(overrides);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record ComponentOverride(
            String stageId,
            String componentId,
            String version,
            String contractVersion,
            String implementation
    ) {
        public ComponentPin asPin() {
            return new ComponentPin(stageId, componentId, version, contractVersion, implementation);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record DeferredStage(String stageId, String reason, String ownerIssue) {
    }
}
