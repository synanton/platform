package org.synanton.synflux.experiment;

import org.synanton.synflux.extraction.ontology.OntologyRelease;
import org.synanton.synflux.extraction.ontology.OntologyReleaseResolver;
import org.synanton.synflux.pipeline.PipelineStage;
import org.synanton.synflux.pipeline.StageContext;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/** Resolves the authoritative Syntology binding before semantic processing and records Factory evidence. */
public final class OntologyBindingStage implements PipelineStage<ExperimentDefinition.Ontology, OntologyRelease> {

    private final String stageId;
    private final ExperimentDefinition.ComponentPin pin;
    private final OntologyReleaseResolver resolver;
    private final StageArtifactRecorder artifacts;
    private final ExperimentRunRecorder recorder;
    private final Clock clock;

    public OntologyBindingStage(
            String stageId,
            ExperimentDefinition.ComponentPin pin,
            OntologyReleaseResolver resolver,
            StageArtifactRecorder artifacts,
            ExperimentRunRecorder recorder,
            Clock clock
    ) {
        this.stageId = requireText(stageId, "stageId");
        this.pin = Objects.requireNonNull(pin, "pin");
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.recorder = Objects.requireNonNull(recorder, "recorder");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public String name() {
        return stageId;
    }

    @Override
    public OntologyRelease apply(ExperimentDefinition.Ontology requested, StageContext context) {
        Instant started = clock.instant();
        ArtifactReference input = artifacts.store("application/json", ExperimentJson.bytes(requested));
        try {
            OntologyRelease resolved = resolver.resolve(context.tenant())
                    .orElseThrow(() -> new IllegalStateException(
                            "No ontology binding could be resolved for the experiment tenant"));
            verifyPinnedOntology(requested, resolved);
            ArtifactReference output = artifacts.store("application/json", ExperimentJson.bytes(resolved));
            recorder.record(new StageObservation(
                    stageId, pin.componentId(), pin.version(), pin.contractVersion(), 1,
                    ExperimentOutcome.SUCCEEDED, input, output, "", "", "", "",
                    started.toString(), clock.instant().toString(), ""));
            recorder.recordOntologyBinding(OntologyBindingObservation.from(stageId, resolved, output));
            return resolved;
        } catch (RuntimeException failure) {
            recorder.record(new StageObservation(
                    stageId, pin.componentId(), pin.version(), pin.contractVersion(), 1,
                    ExperimentOutcome.FAILED, input, null, "", "", "", "",
                    started.toString(), clock.instant().toString(),
                    failure.getClass().getSimpleName() + ": " + failure.getMessage()));
            throw failure;
        }
    }

    private static void verifyPinnedOntology(
            ExperimentDefinition.Ontology requested, OntologyRelease resolved) {
        if (!requested.ontologyId().equals(resolved.ontologyId())
                || !requested.releaseId().equals(resolved.releaseId())
                || !requested.releaseDigest().equals(resolved.releaseDigest())) {
            throw new IllegalStateException(
                    "Resolved ontology binding does not match the pinned experiment ontology definition");
        }
    }

    private static String requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " must not be blank");
        }
        return value;
    }
}
