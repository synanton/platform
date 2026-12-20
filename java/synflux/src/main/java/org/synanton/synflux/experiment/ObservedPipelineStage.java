package org.synanton.synflux.experiment;

import org.synanton.synflux.pipeline.PipelineStage;
import org.synanton.synflux.pipeline.StageContext;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Function;

/**
 * Decorates an existing PipelineStage implementation with artifact observation and outcome recording.
 * It does not add another runner or change downstream stage contracts.
 */
public final class ObservedPipelineStage<In, Out> implements PipelineStage<In, Out> {

    private final String stageId;
    private final String componentId;
    private final String componentVersion;
    private final String contractVersion;
    private final PipelineStage<In, Out> delegate;
    private final StageArtifactRecorder artifacts;
    private final ExperimentRunRecorder recorder;
    private final Clock clock;
    private final String inputMediaType;
    private final Function<In, byte[]> inputEncoder;
    private final String outputMediaType;
    private final Function<Out, byte[]> outputEncoder;
    private final Function<Out, ExperimentOutcome> outcomeResolver;

    public ObservedPipelineStage(
            String stageId,
            String componentId,
            String componentVersion,
            String contractVersion,
            PipelineStage<In, Out> delegate,
            StageArtifactRecorder artifacts,
            ExperimentRunRecorder recorder,
            Clock clock,
            String inputMediaType,
            Function<In, byte[]> inputEncoder,
            String outputMediaType,
            Function<Out, byte[]> outputEncoder,
            Function<Out, ExperimentOutcome> outcomeResolver) {
        this.stageId = Objects.requireNonNull(stageId);
        this.componentId = Objects.requireNonNull(componentId);
        this.componentVersion = Objects.requireNonNull(componentVersion);
        this.contractVersion = Objects.requireNonNull(contractVersion);
        this.delegate = Objects.requireNonNull(delegate);
        this.artifacts = Objects.requireNonNull(artifacts);
        this.recorder = Objects.requireNonNull(recorder);
        this.clock = Objects.requireNonNull(clock);
        this.inputMediaType = Objects.requireNonNull(inputMediaType);
        this.inputEncoder = Objects.requireNonNull(inputEncoder);
        this.outputMediaType = Objects.requireNonNull(outputMediaType);
        this.outputEncoder = Objects.requireNonNull(outputEncoder);
        this.outcomeResolver = Objects.requireNonNull(outcomeResolver);
    }

    @Override
    public String name() {
        return delegate.name();
    }

    @Override
    public Out apply(In input, StageContext context) {
        Instant started = clock.instant();
        ArtifactReference inputArtifact = artifacts.store(inputMediaType, inputEncoder.apply(input));
        try {
            Out output = delegate.apply(input, context);
            ArtifactReference outputArtifact = artifacts.store(outputMediaType, outputEncoder.apply(output));
            recorder.record(new StageObservation(
                    stageId, componentId, componentVersion, contractVersion, 1,
                    outcomeResolver.apply(output), inputArtifact, outputArtifact,
                    "", "", "", "",
                    started.toString(), clock.instant().toString(), ""));
            return output;
        } catch (RuntimeException failure) {
            recorder.record(new StageObservation(
                    stageId, componentId, componentVersion, contractVersion, 1,
                    ExperimentOutcome.FAILED, inputArtifact, null,
                    "", "", "", "",
                    started.toString(), clock.instant().toString(),
                    failure.getClass().getSimpleName() + ": " + failure.getMessage()));
            throw failure;
        }
    }
}
