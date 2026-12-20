package org.synanton.synflux.experiment;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Loads and fail-closed validates the pinned reference experiment definition. */
public final class ExperimentDefinitionLoader {

    private static final Pattern HEX_64 = Pattern.compile("[0-9a-f]{64}");

    private ExperimentDefinitionLoader() {
    }

    public record LoadedExperiment(
            ExperimentDefinition definition,
            String definitionSha256,
            byte[] sourceBytes,
            byte[] goldBytes,
            Map<String, ExperimentDefinition.ComponentPin> componentPins
    ) {
        public Map<String, ExperimentDefinition.ComponentPin> pinsForVariant(String variantId) {
            ExperimentDefinition.Variant variant = definition.variants().stream()
                    .filter(candidate -> candidate.variantId().equals(variantId))
                    .findFirst()
                    .orElseThrow(() -> new ExperimentDefinitionException(
                            "unknown variant: " + variantId));
            Map<String, ExperimentDefinition.ComponentPin> resolved = new LinkedHashMap<>(componentPins);
            for (ExperimentDefinition.ComponentOverride override : variant.overrides()) {
                resolved.put(override.stageId(), override.asPin());
            }
            return Map.copyOf(resolved);
        }
    }

    public static class ExperimentDefinitionException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        public ExperimentDefinitionException(String message) {
            super(message);
        }
    }

    public static LoadedExperiment load(Path repositoryRoot, Path definitionPath) {
        requireText(repositoryRoot, "repositoryRoot");
        requireText(definitionPath, "definitionPath");
        Path root = repositoryRoot.toAbsolutePath().normalize();
        byte[] definitionBytes;
        try {
            definitionBytes = Files.readAllBytes(definitionPath);
        } catch (IOException e) {
            throw new ExperimentDefinitionException("cannot read experiment definition: " + definitionPath);
        }
        ExperimentDefinition definition = ExperimentJson.read(definitionBytes, ExperimentDefinition.class);
        validateShape(definition);
        String definitionSha256 = ExperimentJson.sha256(ExperimentJson.bytes(definition));

        Path source = repoFile(root, definition.fixture().sourcePath(), "fixture.source_path");
        Path gold = repoFile(root, definition.fixture().goldPath(), "fixture.gold_path");
        byte[] sourceBytes = readBytes(source, "fixture source");
        byte[] goldBytes = readBytes(gold, "fixture gold");
        requireDigest(sourceBytes, definition.fixture().sourceSha256(), "fixture.source_sha256");
        requireDigest(goldBytes, definition.fixture().goldSha256(), "fixture.gold_sha256");
        validateGold(definition, goldBytes);

        Map<String, ExperimentDefinition.ComponentPin> pins = new LinkedHashMap<>();
        for (ExperimentDefinition.ComponentPin pin : definition.components()) {
            pins.put(pin.stageId(), pin);
        }
        return new LoadedExperiment(definition, definitionSha256, sourceBytes, goldBytes, Map.copyOf(pins));
    }

    private static void validateShape(ExperimentDefinition definition) {
        if (!ExperimentDefinition.SCHEMA_VERSION.equals(definition.schemaVersion())) {
            throw new ExperimentDefinitionException("unsupported schema_version: " + definition.schemaVersion());
        }
        requireText(definition.experimentId(), "experiment_id");
        if (definition.revision() <= 0) {
            throw new ExperimentDefinitionException("revision must be positive");
        }
        requireText(definition.question(), "question");
        requireText(definition.fixture(), "fixture");
        requireText(definition.fixture().fixtureVersion(), "fixture.fixture_version");
        requireText(definition.fixture().sourcePath(), "fixture.source_path");
        requireText(definition.fixture().goldPath(), "fixture.gold_path");
        requireDigest(definition.fixture().sourceSha256(), "fixture.source_sha256");
        requireDigest(definition.fixture().goldSha256(), "fixture.gold_sha256");
        requireText(definition.ontology(), "ontology");
        requireText(definition.ontology().ontologyId(), "ontology.ontology_id");
        requireText(definition.ontology().releaseId(), "ontology.release_id");
        requireText(definition.ontology().releaseDigest(), "ontology.release_digest");
        requireText(definition.evaluation(), "evaluation");
        requireText(definition.evaluation().planId(), "evaluation.plan_id");
        requireText(definition.evaluation().evaluatorVersion(), "evaluation.evaluator_version");
        requireText(definition.evaluation().metricDefinitionVersion(),
                "evaluation.metric_definition_version");
        requireText(definition.runPolicy(), "run_policy");
        if (!"regex".equals(definition.runPolicy().extractionProvider())) {
            throw new ExperimentDefinitionException(
                    "this deterministic slice requires extraction_provider=regex");
        }
        if (definition.runPolicy().graphEnabled() || definition.runPolicy().captureEnabled()
                || definition.runPolicy().hostedCallsAllowed() || definition.runPolicy().trainingAllowed()
                || definition.runPolicy().sealedTestAllowed()) {
            throw new ExperimentDefinitionException(
                    "run_policy enables graph/capture/hosted/training/sealed access; refusing");
        }
        requireText(definition.pipeline(), "pipeline");
        requireText(definition.pipeline().pipelineId(), "pipeline.pipeline_id");
        if (definition.pipeline().revision() <= 0) {
            throw new ExperimentDefinitionException("pipeline.revision must be positive");
        }
        if (definition.pipeline().stages().isEmpty()) {
            throw new ExperimentDefinitionException("pipeline.stages must not be empty");
        }
        requireUnique(definition.pipeline().stages(), "pipeline stages");
        Set<String> stages = new HashSet<>(definition.pipeline().stages());
        if (definition.components().isEmpty()) {
            throw new ExperimentDefinitionException("components must not be empty");
        }
        Set<String> componentStages = new HashSet<>();
        for (ExperimentDefinition.ComponentPin pin : definition.components()) {
            requireComponent(pin.stageId(), pin.componentId(), pin.version(),
                    pin.contractVersion(), pin.implementation(), "component");
            if (!stages.contains(pin.stageId())) {
                throw new ExperimentDefinitionException(
                        "component stage not declared in pipeline: " + pin.stageId());
            }
            if (!componentStages.add(pin.stageId())) {
                throw new ExperimentDefinitionException("duplicate component pin for stage: " + pin.stageId());
            }
        }
        if (!componentStages.containsAll(stages)) {
            throw new ExperimentDefinitionException("pipeline stages must all have a component pin");
        }
        if (definition.variants().isEmpty()) {
            throw new ExperimentDefinitionException("variants must not be empty");
        }
        Set<String> variantIds = new HashSet<>();
        for (ExperimentDefinition.Variant variant : definition.variants()) {
            requireText(variant.variantId(), "variant_id");
            if (!variantIds.add(variant.variantId())) {
                throw new ExperimentDefinitionException("duplicate variant_id: " + variant.variantId());
            }
            Set<String> overridden = new HashSet<>();
            for (ExperimentDefinition.ComponentOverride override : variant.overrides()) {
                requireComponent(override.stageId(), override.componentId(), override.version(),
                        override.contractVersion(), override.implementation(), "variant override");
                if (!stages.contains(override.stageId())) {
                    throw new ExperimentDefinitionException(
                            "variant override stage not in pipeline: " + override.stageId());
                }
                if (!overridden.add(override.stageId())) {
                    throw new ExperimentDefinitionException(
                            "duplicate variant override for stage: " + override.stageId());
                }
            }
        }
        Set<String> deferredIds = new HashSet<>();
        for (ExperimentDefinition.DeferredStage deferred : definition.deferredStages()) {
            requireText(deferred.stageId(), "deferred_stage.stage_id");
            requireText(deferred.reason(), "deferred_stage.reason");
            requireText(deferred.ownerIssue(), "deferred_stage.owner_issue");
            if (!deferredIds.add(deferred.stageId())) {
                throw new ExperimentDefinitionException("duplicate deferred stage: " + deferred.stageId());
            }
            if (stages.contains(deferred.stageId())) {
                throw new ExperimentDefinitionException(
                        "stage cannot be both wired and deferred: " + deferred.stageId());
            }
        }
    }

    private static void validateGold(ExperimentDefinition definition, byte[] goldBytes) {
        JsonNode gold = ExperimentJson.tree(goldBytes);
        JsonNode fixture = gold.path("fixture");
        JsonNode ontology = gold.path("ontology");
        if (!definition.fixture().fixtureVersion().equals(fixture.path("fixtureVersion").asText())) {
            throw new ExperimentDefinitionException("gold fixtureVersion does not match definition");
        }
        if (!definition.fixture().sourceSha256().equals(fixture.path("sourceSha256").asText())) {
            throw new ExperimentDefinitionException("gold fixture sourceSha256 does not match definition");
        }
        if (!definition.ontology().ontologyId().equals(ontology.path("ontologyId").asText())
                || !definition.ontology().releaseId().equals(ontology.path("releaseId").asText())
                || !definition.ontology().releaseDigest().equals(ontology.path("releaseDigest").asText())) {
            throw new ExperimentDefinitionException("gold ontology pin does not match definition");
        }
    }

    private static Path repoFile(Path root, String relative, String label) {
        requireText(relative, label);
        Path path = Path.of(relative);
        if (path.isAbsolute()) {
            throw new ExperimentDefinitionException(label + " must be repository-relative");
        }
        Path resolved = root.resolve(path).normalize();
        if (!resolved.startsWith(root)) {
            throw new ExperimentDefinitionException(label + " escapes repository root");
        }
        if (!Files.isRegularFile(resolved)) {
            throw new ExperimentDefinitionException(label + " file missing: " + relative);
        }
        return resolved;
    }

    private static byte[] readBytes(Path path, String label) {
        try {
            return Files.readAllBytes(path);
        } catch (IOException e) {
            throw new ExperimentDefinitionException("cannot read " + label + ": " + path);
        }
    }

    private static void requireDigest(byte[] bytes, String expected, String label) {
        requireDigest(expected, label);
        String actual = ExperimentJson.sha256(bytes);
        if (!actual.equals(expected)) {
            throw new ExperimentDefinitionException(label + " digest mismatch: expected "
                    + expected + ", got " + actual);
        }
    }

    private static void requireComponent(String stageId, String componentId, String version,
                                         String contractVersion, String implementation, String label) {
        requireText(stageId, label + ".stage_id");
        requireText(componentId, label + ".component_id");
        requireText(version, label + ".version");
        requireText(contractVersion, label + ".contract_version");
        requireText(implementation, label + ".implementation");
    }

    private static void requireUnique(List<String> values, String label) {
        if (new HashSet<>(values).size() != values.size()) {
            throw new ExperimentDefinitionException(label + " contains duplicates");
        }
    }

    private static void requireText(Object value, String label) {
        if (value == null || value.toString().isBlank()) {
            throw new ExperimentDefinitionException(label + " must not be blank");
        }
    }

    private static void requireDigest(String value, String label) {
        if (value == null || !HEX_64.matcher(value).matches()) {
            throw new ExperimentDefinitionException(label + " must be 64 lowercase hex");
        }
    }
}
