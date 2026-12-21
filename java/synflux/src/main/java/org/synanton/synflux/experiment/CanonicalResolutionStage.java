package org.synanton.synflux.experiment;

import org.synanton.synflux.extraction.ontology.HttpSyntologyOntologyReleaseResolver;
import org.synanton.synflux.extraction.ontology.OntologyRelease;
import org.synanton.synflux.pipeline.PipelineStage;
import org.synanton.synflux.pipeline.StageContext;
import org.synanton.synflux.resolution.CanonicalCatalog;
import org.synanton.synflux.resolution.DeterministicEntityResolver;
import org.synanton.synflux.resolution.MentionRef;
import org.synanton.synflux.resolution.ResolutionResult;
import org.synanton.synflux.resolution.ResolutionStatus;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Thin Factory stage adapter over the existing deterministic entity resolver. */
public final class CanonicalResolutionStage
        implements PipelineStage<CanonicalResolutionInput, CanonicalResolutionReport> {

    public static final String UPSTREAM_MENTION_EXTRACTION_STATUS = "NOT_RUN";
    public static final String SYNTHETIC_INPUT_DIAGNOSTIC =
            "SYNTHETIC_CANDIDATE_INPUT: upstream mention extraction/typing remains NOT_RUN (#992)";
    private static final Pattern SHA256 = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern PREFIXED_SHA256 = Pattern.compile("^sha256:[0-9a-f]{64}$");
    private static final Set<String> PERSISTENT_SOURCES = Set.of("WORKSPACE_DEFAULT");
    private static final Set<String> NON_PERSISTENT_SOURCES = Set.of(
            "EXPLICIT_RUN", "EXPLICIT_PROJECT_RELEASE", "LEGACY_ACTIVE_DEFAULT");

    private final String stageId;
    private final ExperimentDefinition.ComponentPin pin;
    private final ExperimentDefinition.Ontology expectedOntology;
    private final StageArtifactRecorder artifacts;
    private final ExperimentRunRecorder recorder;
    private final Clock clock;

    public CanonicalResolutionStage(
            String stageId,
            ExperimentDefinition.ComponentPin pin,
            ExperimentDefinition.Ontology expectedOntology,
            StageArtifactRecorder artifacts,
            ExperimentRunRecorder recorder,
            Clock clock
    ) {
        this.stageId = requireText(stageId, "stageId");
        this.pin = Objects.requireNonNull(pin, "pin");
        this.expectedOntology = Objects.requireNonNull(expectedOntology, "expectedOntology");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.recorder = Objects.requireNonNull(recorder, "recorder");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public String name() {
        return stageId;
    }

    @Override
    public CanonicalResolutionReport apply(CanonicalResolutionInput input, StageContext context) {
        Instant started = clock.instant();
        ArtifactReference inputArtifact = null;
        try {
            inputArtifact = artifacts.store("application/json", ExperimentJson.bytes(input));
            validateInput(input, context);
            CanonicalCatalog catalog = input.catalog();
            DeterministicEntityResolver resolver = new DeterministicEntityResolver(catalog);
            List<CanonicalResolutionReport.CandidateResolution> results = new ArrayList<>();
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (CanonicalResolutionOutcome outcome : CanonicalResolutionOutcome.values()) {
                counts.put(outcome.name(), 0);
            }
            for (TypedMentionCandidate candidate : input.candidates()) {
                ResolutionResult resolution = resolver.resolve(new MentionRef(
                        candidate.mentionId(), candidate.surfaceForm(), candidate.proposedType()));
                CanonicalResolutionOutcome outcome = outcomeOf(resolution.status());
                counts.put(outcome.name(), counts.get(outcome.name()) + 1);
                results.add(new CanonicalResolutionReport.CandidateResolution(
                        resolution.mentionId(), candidate.surfaceForm(), candidate.proposedType(),
                        resolution.normalizedSurface(), outcome, resolution.status().name(),
                        resolution.canonicalId(), resolution.canonicalLabel(),
                        resolution.matchMethod(), resolution.reason(),
                        resolution.strategyVersion(), resolution.catalogVersion(),
                        resolution.catalogDigest(), candidate.sourceContentRefId(),
                        candidate.sourceVersionId(), candidate.chunkOrdinal(),
                        candidate.charStart(), candidate.charEnd(), candidate.context(),
                        candidate.extractionGeneration()));
            }
            OntologyRelease binding = input.binding();
            CanonicalCatalogPin catalogPin = input.catalogPin();
            CanonicalResolutionReport report = new CanonicalResolutionReport(
                    CanonicalResolutionReport.SCHEMA_VERSION,
                    input.tenantId(),
                    binding.bindingSource(),
                    binding.bindingId(),
                    binding.bindingRevision(),
                    binding.bindingScopeType(),
                    binding.bindingScopeKey(),
                    binding.projectReleaseId(),
                    binding.projectReleaseDigest(),
                    binding.ontologyId(),
                    binding.releaseId(),
                    binding.releaseDigest(),
                    binding.bindingContractVersion(),
                    catalog.version(),
                    catalogPin.catalogDigest(),
                    DeterministicEntityResolver.STRATEGY_VERSION,
                    input.upstreamMentionExtractionStatus(),
                    counts,
                    results,
                    List.of(input.upstreamMentionExtractionDiagnostic()));
            ArtifactReference output = artifacts.store("application/json", ExperimentJson.bytes(report));
            ExperimentOutcome stageOutcome = results.stream()
                    .allMatch(result -> result.outcome() == CanonicalResolutionOutcome.RESOLVED)
                    ? ExperimentOutcome.SUCCEEDED : ExperimentOutcome.PARTIAL;
            recorder.record(new StageObservation(
                    stageId, pin.componentId(), pin.version(), pin.contractVersion(), 1,
                    stageOutcome, inputArtifact, output, "", "", "", "",
                    started.toString(), clock.instant().toString(),
                    input.upstreamMentionExtractionDiagnostic()));
            recorder.recordCanonicalResolution(
                    CanonicalResolutionObservation.from(stageId, report, output));
            return report;
        } catch (RuntimeException failure) {
            recorder.clearCanonicalResolution();
            recorder.record(new StageObservation(
                    stageId, pin.componentId(), pin.version(), pin.contractVersion(), 1,
                    ExperimentOutcome.FAILED, inputArtifact, null, "", "", "", "",
                    started.toString(), clock.instant().toString(),
                    failure.getClass().getSimpleName() + ": " + failure.getMessage()));
            throw failure;
        }
    }

    private void validateInput(CanonicalResolutionInput input, StageContext context) {
        if (input == null) {
            throw invalid("Canonical resolution input is missing");
        }
        String contextTenant = context == null ? null : context.tenant();
        if (blank(contextTenant) || blank(input.tenantId())
                || !contextTenant.equals(input.tenantId())) {
            throw invalid("Canonical resolution tenant does not match the stage context tenant");
        }
        validateBinding(input.binding(), contextTenant);
        validateCatalogPin(input.catalog(), input.catalogPin(), input.binding());
        if (blank(input.upstreamMentionExtractionStatus())
                || !Set.of(UPSTREAM_MENTION_EXTRACTION_STATUS,
                MentionExtractionStage.UPSTREAM_MENTION_EXTRACTION_STATUS)
                .contains(input.upstreamMentionExtractionStatus())) {
            throw invalid("Upstream mention extraction status is missing or unsupported");
        }
        if (blank(input.upstreamMentionExtractionDiagnostic())) {
            throw invalid("Upstream mention extraction diagnostic is missing");
        }
        validateCandidates(input.candidates(), input.upstreamMentionExtractionStatus());
    }

    private void validateBinding(OntologyRelease binding, String tenantId) {
        if (binding == null) {
            throw invalid("Ontology binding is missing");
        }
        String source = binding.bindingSource();
        if (blank(source)) {
            throw invalid("Ontology binding source is missing");
        }
        if (!PERSISTENT_SOURCES.contains(source) && !NON_PERSISTENT_SOURCES.contains(source)) {
            throw invalid("Ontology binding is invalid or revoked: " + source);
        }
        if (!HttpSyntologyOntologyReleaseResolver.SUPPORTED_BINDING_CONTRACT_VERSION
                .equals(binding.bindingContractVersion())) {
            throw invalid("Ontology binding contract version is missing or unsupported");
        }
        if (!expectedOntology.ontologyId().equals(binding.ontologyId())) {
            throw invalid("Ontology binding does not match the pinned ontology identity");
        }
        if (!expectedOntology.releaseId().equals(binding.releaseId())) {
            throw invalid("Ontology binding release does not match the pinned ontology release");
        }
        if (binding.releaseDigest() == null
                || !SHA256.matcher(binding.releaseDigest()).matches()
                || !expectedOntology.releaseDigest().equals(binding.releaseDigest())) {
            throw invalid("Ontology binding digest does not match the pinned ontology release");
        }
        if (PERSISTENT_SOURCES.contains(source)) {
            if (blank(binding.bindingId())
                    || binding.bindingRevision() == null || binding.bindingRevision() <= 0
                    || !"WORKSPACE_DEFAULT".equals(binding.bindingScopeType())
                    || blank(binding.bindingScopeKey())
                    || !tenantId.equals(binding.bindingScopeKey())
                    || blank(binding.projectReleaseId())
                    || binding.projectReleaseDigest() == null
                    || !PREFIXED_SHA256.matcher(binding.projectReleaseDigest()).matches()) {
                throw invalid("Workspace ontology binding identity, tenant scope or project release evidence is invalid");
            }
        } else {
            if (binding.bindingId() != null || binding.bindingRevision() != null
                    || binding.bindingScopeType() != null || binding.bindingScopeKey() != null) {
                throw invalid("Non-persistent ontology binding unexpectedly carries binding identity");
            }
            if ("LEGACY_ACTIVE_DEFAULT".equals(source)) {
                if (binding.projectReleaseId() != null || binding.projectReleaseDigest() != null) {
                    throw invalid("Legacy ontology binding unexpectedly carries project release identity");
                }
            } else if (blank(binding.projectReleaseId())
                    || binding.projectReleaseDigest() == null
                    || !PREFIXED_SHA256.matcher(binding.projectReleaseDigest()).matches()) {
                throw invalid("Explicit ontology binding is missing exact project release evidence");
            }
        }
    }

    private void validateCatalogPin(
            CanonicalCatalog catalog, CanonicalCatalogPin pin, OntologyRelease binding) {
        if (catalog == null || pin == null) {
            throw invalid("Canonical catalog or catalog pin is missing");
        }
        if (blank(pin.ontologyId()) || blank(pin.ontologyReleaseId())
                || blank(pin.ontologyReleaseDigest()) || blank(pin.catalogVersion())
                || blank(pin.catalogDigest())) {
            throw invalid("Canonical catalog pin is incomplete");
        }
        if (!pin.ontologyId().equals(binding.ontologyId())
                || !pin.ontologyReleaseId().equals(binding.releaseId())
                || !pin.ontologyReleaseDigest().equals(binding.releaseDigest())) {
            throw invalid("Canonical catalog pin does not match the pinned ontology release");
        }
        if (!SHA256.matcher(pin.catalogDigest()).matches()
                || !pin.catalogVersion().equals(catalog.version())
                || !pin.catalogDigest().equals(catalog.digest())) {
            throw invalid("Canonical catalog does not match the pinned catalog version or digest");
        }
    }

    private void validateCandidates(
            List<TypedMentionCandidate> candidates, String upstreamStatus) {
        if (candidates == null) {
            throw invalid("Candidate input is missing");
        }
        Set<String> mentionIds = new HashSet<>();
        for (TypedMentionCandidate candidate : candidates) {
            if (candidate == null) {
                throw invalid("Candidate input contains a null candidate");
            }
            if (blank(candidate.mentionId())) {
                throw invalid("Candidate input has a blank mentionId");
            }
            if (blank(candidate.surfaceForm())) {
                throw invalid("Candidate input has a blank surfaceForm");
            }
            if (blank(candidate.proposedType())) {
                throw invalid("Candidate input has a blank proposedType");
            }
            if (MentionExtractionStage.UPSTREAM_MENTION_EXTRACTION_STATUS.equals(upstreamStatus)
                    && !candidate.hasCompleteSourceEvidence()) {
                throw invalid("Candidate source evidence is incomplete for " + candidate.mentionId());
            }
            if (!mentionIds.add(candidate.mentionId())) {
                throw invalid("Candidate input has duplicate mentionId: " + candidate.mentionId());
            }
        }
    }

    private static CanonicalResolutionOutcome outcomeOf(ResolutionStatus status) {
        return switch (status) {
            case RESOLVED -> CanonicalResolutionOutcome.RESOLVED;
            case UNRESOLVED -> CanonicalResolutionOutcome.UNRESOLVED;
            case AMBIGUOUS -> CanonicalResolutionOutcome.AMBIGUOUS;
            case TYPE_MISMATCH -> CanonicalResolutionOutcome.REJECTED;
        };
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
