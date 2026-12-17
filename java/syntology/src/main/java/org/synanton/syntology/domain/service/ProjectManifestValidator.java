package org.synanton.syntology.domain.service;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;
import org.synanton.syntology.domain.model.OntologyVersion;
import org.synanton.syntology.domain.model.project.ProjectManifest;
import org.synanton.syntology.domain.model.project.ProjectManifestValidationResult;
import org.synanton.syntology.domain.port.out.MetadataRepository;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Strict, deterministic Project Manifest v1 decoding and semantic validation.
 * Dependency nodes are exact artifact revisions; unspecified node kinds and stage configuration are rejected.
 */
@Service
public class ProjectManifestValidator {
    private static final ObjectMapper MAPPER = new ObjectMapper(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
    private static final Pattern SHA_256 = Pattern.compile("sha256:[0-9a-f]{64}");
    private static final Set<String> MANIFEST_FIELDS = Set.of(
            "manifest_version", "project_id", "project_revision", "project_profile", "artifacts",
            "stages", "dependencies", "ontology_modules", "validation_refs", "provenance", "manifest_digest");
    private static final Set<String> ARTIFACT_FIELDS = Set.of(
            "artifact_id", "artifact_kind", "artifact_revision", "content_digest", "media_type",
            "profile_id", "provenance_ref");
    private static final Set<String> STAGE_FIELDS = Set.of("stage_id", "applicability", "rationale");
    private static final Set<String> DEPENDENCY_FIELDS = Set.of("from", "to", "relation");
    private static final Set<String> MODULE_FIELDS = Set.of(
            "ontology_definition_id", "ontology_release_id", "ontology_release_digest");
    private static final Set<String> VALIDATION_FIELDS = Set.of(
            "validation_run_id", "validator_version", "profile_version", "result_digest");
    private static final Set<String> PROVENANCE_FIELDS = Set.of("created_by", "source_refs", "change_request");

    private final MetadataRepository metadataRepository;
    private final ProjectManifestDigest manifestDigest;

    public ProjectManifestValidator(MetadataRepository metadataRepository, ProjectManifestDigest manifestDigest) {
        this.metadataRepository = metadataRepository;
        this.manifestDigest = manifestDigest;
    }

    /**
     * Validates a manifest and its declared digest. Tenant and actor identities must come from verified context.
     */
    public ProjectManifestValidationResult validate(
            @Nullable String tenantId, @Nullable String actorId, @Nullable String json) {
        return evaluate(tenantId, actorId, json, true);
    }

    /**
     * Validates content and calculates its digest without requiring a declared digest.
     * Tenant and actor identities must come from verified calling context.
     */
    public ProjectManifestValidationResult generateDigest(
            @Nullable String tenantId, @Nullable String actorId, @Nullable String json) {
        return evaluate(tenantId, actorId, json, false);
    }

    private ProjectManifestValidationResult evaluate(
            @Nullable String tenantId, @Nullable String actorId, @Nullable String json, boolean digestRequired) {
        List<ProjectManifestValidationResult.Diagnostic> diagnostics = new ArrayList<>();
        DecodedManifest decoded = decode(json, digestRequired, diagnostics);
        if (decoded == null) {
            return new ProjectManifestValidationResult(false, null, diagnostics);
        }

        String computedDigest = null;
        try {
            computedDigest = manifestDigest.calculate(decoded.json());
        } catch (IllegalArgumentException ex) {
            error(diagnostics, "canonicalization_failed", "", null,
                    "Manifest cannot be canonicalized using RFC 8785.",
                    "Supply valid I-JSON values and retry.");
        }

        ProjectManifest manifest = decoded.manifest();
        validateArtifacts(manifest.artifacts(), diagnostics);
        validateStages(manifest.stages(), diagnostics);
        validateDependencies(manifest, diagnostics);
        validateValidationRefs(manifest.validationRefs(), diagnostics);
        validateProvenance(actorId, manifest.provenance(), diagnostics);
        validateOntologyModules(tenantId, manifest.ontologyModules(), diagnostics);

        String declaredDigest = manifest.manifestDigest();
        if (digestRequired && declaredDigest != null && computedDigest != null
                && SHA_256.matcher(declaredDigest).matches() && !MessageDigest.isEqual(
                        declaredDigest.getBytes(StandardCharsets.US_ASCII),
                        computedDigest.getBytes(StandardCharsets.US_ASCII))) {
            error(diagnostics, "manifest_digest_mismatch", "/manifest_digest", null,
                    "Declared manifest digest does not match the computed digest " + computedDigest + ".",
                    "If this exact manifest content is intended, replace manifest_digest with the computed value.");
        }
        return new ProjectManifestValidationResult(diagnostics.isEmpty(), computedDigest, diagnostics);
    }

    private DecodedManifest decode(
            @Nullable String json,
            boolean digestRequired,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        if (json == null) {
            error(diagnostics, "malformed_json", "", null,
                    "Manifest JSON is required.", "Supply a JSON object containing a Project Manifest v1.");
            return null;
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(json);
        } catch (JsonProcessingException ex) {
            error(diagnostics, "malformed_json", "", null,
                    "Manifest is not valid JSON or contains duplicate object keys: " + ex.getOriginalMessage(),
                    "Fix the JSON syntax and remove duplicate object keys.");
            return null;
        }
        if (root == null || !root.isObject()) {
            error(diagnostics, "malformed_manifest", "", null,
                    "Manifest root must be a JSON object.", "Supply a Project Manifest v1 JSON object.");
            return null;
        }
        if (!hasValidUnicode(root, "", diagnostics)) {
            return null;
        }
        rejectUnknownFields(root, MANIFEST_FIELDS, "", diagnostics);

        int version = requiredInt(root, "manifest_version", "", diagnostics);
        if (version != ProjectManifest.SUPPORTED_VERSION) {
            error(diagnostics, "unsupported_manifest_version", "/manifest_version", null,
                    "Unsupported manifest_version " + version + "; supported version is 1.",
                    "Set manifest_version to 1 or use a validator that supports the declared version.");
        }
        long projectRevision = requiredRevision(root, "project_revision", "", diagnostics);
        List<ProjectManifest.Artifact> artifacts = decodeArtifacts(root.get("artifacts"), diagnostics);
        List<ProjectManifest.Stage> stages = decodeStages(root.get("stages"), diagnostics);
        List<ProjectManifest.Dependency> dependencies = decodeDependencies(root.get("dependencies"), diagnostics);
        List<ProjectManifest.OntologyModule> modules = decodeModules(root.get("ontology_modules"), diagnostics);
        List<ProjectManifest.ValidationRef> validationRefs = decodeValidationRefs(
                root.get("validation_refs"), diagnostics);
        ProjectManifest.Provenance provenance = decodeProvenance(root.get("provenance"), diagnostics);
        requireArray(root, "artifacts", "", diagnostics);
        requireArray(root, "stages", "", diagnostics);
        requireArray(root, "dependencies", "", diagnostics);
        requireArray(root, "ontology_modules", "", diagnostics);
        requireArray(root, "validation_refs", "", diagnostics);
        requireObject(root, "provenance", "", diagnostics);

        String declaredDigest = digestRequired
                ? requiredText(root, "manifest_digest", "", diagnostics)
                : optionalText(root, "manifest_digest", "", false, diagnostics);
        if (declaredDigest != null && !SHA_256.matcher(declaredDigest).matches()) {
            error(diagnostics, "invalid_digest", "/manifest_digest", null,
                    "manifest_digest must use sha256: followed by 64 lowercase hexadecimal characters.",
                    "Supply the SHA-256 digest in sha256:<lowercase-hex> form.");
        }

        ProjectManifest manifest = new ProjectManifest(
                version,
                requiredText(root, "project_id", "", diagnostics),
                projectRevision,
                requiredText(root, "project_profile", "", diagnostics),
                artifacts,
                stages,
                dependencies,
                modules,
                validationRefs,
                provenance,
                declaredDigest
        );
        return diagnostics.isEmpty() ? new DecodedManifest(root, manifest) : null;
    }

    private List<ProjectManifest.Artifact> decodeArtifacts(
            @Nullable JsonNode array,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        List<ProjectManifest.Artifact> artifacts = new ArrayList<>();
        if (array == null || !array.isArray()) {
            return artifacts;
        }
        for (int index = 0; index < array.size(); index++) {
            JsonNode node = array.get(index);
            String path = "/artifacts/" + index;
            if (!requireObjectValue(node, path, diagnostics)) {
                continue;
            }
            rejectUnknownFields(node, ARTIFACT_FIELDS, path, diagnostics);
            String artifactId = requiredText(node, "artifact_id", path, diagnostics);
            String kindValue = requiredText(node, "artifact_kind", path, diagnostics);
            ProjectManifest.ArtifactKind kind = kindValue == null ? null
                    : ProjectManifest.ArtifactKind.fromWire(kindValue).orElse(null);
            if (kindValue != null && kind == null) {
                error(diagnostics, "unsupported_artifact_kind", path + "/artifact_kind", artifactId,
                        "Unsupported artifact_kind " + kindValue + ".",
                        "Use an artifact kind explicitly supported by Project Manifest v1.");
            }
            String contentDigest = requiredText(node, "content_digest", path, diagnostics);
            validateDigest(contentDigest, path + "/content_digest", artifactId, diagnostics);
            artifacts.add(new ProjectManifest.Artifact(
                    artifactId,
                    kind,
                    requiredRevision(node, "artifact_revision", path, diagnostics),
                    contentDigest,
                    requiredText(node, "media_type", path, diagnostics),
                    optionalText(node, "profile_id", path, false, diagnostics),
                    requiredText(node, "provenance_ref", path, diagnostics)
            ));
        }
        return artifacts;
    }

    private List<ProjectManifest.Stage> decodeStages(
            @Nullable JsonNode array,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        List<ProjectManifest.Stage> stages = new ArrayList<>();
        if (array == null || !array.isArray()) {
            return stages;
        }
        for (int index = 0; index < array.size(); index++) {
            JsonNode node = array.get(index);
            String path = "/stages/" + index;
            if (!requireObjectValue(node, path, diagnostics)) {
                continue;
            }
            rejectUnknownFields(node, STAGE_FIELDS, path, diagnostics);
            String applicabilityValue = requiredText(node, "applicability", path, diagnostics);
            ProjectManifest.Applicability applicability = applicabilityValue == null ? null
                    : ProjectManifest.Applicability.fromWire(applicabilityValue).orElse(null);
            if (applicabilityValue != null && applicability == null) {
                error(diagnostics, "unsupported_applicability", path + "/applicability", null,
                        "Unsupported stage applicability " + applicabilityValue + ".",
                        "Use required, optional, or not_applicable.");
            }
            stages.add(new ProjectManifest.Stage(
                    requiredText(node, "stage_id", path, diagnostics),
                    applicability,
                    optionalText(node, "rationale", path, true, diagnostics)
            ));
        }
        return stages;
    }

    private List<ProjectManifest.Dependency> decodeDependencies(
            @Nullable JsonNode array,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        List<ProjectManifest.Dependency> dependencies = new ArrayList<>();
        if (array == null || !array.isArray()) {
            return dependencies;
        }
        for (int index = 0; index < array.size(); index++) {
            JsonNode node = array.get(index);
            String path = "/dependencies/" + index;
            if (!requireObjectValue(node, path, diagnostics)) {
                continue;
            }
            rejectUnknownFields(node, DEPENDENCY_FIELDS, path, diagnostics);
            String relationValue = requiredText(node, "relation", path, diagnostics);
            ProjectManifest.DependencyRelation relation = relationValue == null ? null
                    : ProjectManifest.DependencyRelation.fromWire(relationValue).orElse(null);
            if (relationValue != null && relation == null) {
                error(diagnostics, "unsupported_dependency_relation", path + "/relation", null,
                        "Unsupported dependency relation " + relationValue + ".",
                        "Use a dependency relation explicitly supported by Project Manifest v1.");
            }
            dependencies.add(new ProjectManifest.Dependency(
                    requiredText(node, "from", path, diagnostics),
                    requiredText(node, "to", path, diagnostics),
                    relation
            ));
        }
        return dependencies;
    }

    private List<ProjectManifest.OntologyModule> decodeModules(
            @Nullable JsonNode array,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        List<ProjectManifest.OntologyModule> modules = new ArrayList<>();
        if (array == null || !array.isArray()) {
            return modules;
        }
        for (int index = 0; index < array.size(); index++) {
            JsonNode node = array.get(index);
            String path = "/ontology_modules/" + index;
            if (!requireObjectValue(node, path, diagnostics)) {
                continue;
            }
            rejectUnknownFields(node, MODULE_FIELDS, path, diagnostics);
            String releaseId = requiredText(node, "ontology_release_id", path, diagnostics);
            if (releaseId != null && ("active".equalsIgnoreCase(releaseId) || "latest".equalsIgnoreCase(releaseId))) {
                error(diagnostics, "floating_release_reference", path + "/ontology_release_id", null,
                        "Ontology module release reference must be exact, not " + releaseId + ".",
                        "Pin an immutable ontology_release_id and its exact digest.");
            }
            String releaseDigest = requiredText(node, "ontology_release_digest", path, diagnostics);
            validateDigest(releaseDigest, path + "/ontology_release_digest", null, diagnostics);
            modules.add(new ProjectManifest.OntologyModule(
                    requiredText(node, "ontology_definition_id", path, diagnostics),
                    releaseId,
                    releaseDigest
            ));
        }
        return modules;
    }

    private List<ProjectManifest.ValidationRef> decodeValidationRefs(
            @Nullable JsonNode array,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        List<ProjectManifest.ValidationRef> references = new ArrayList<>();
        if (array == null || !array.isArray()) {
            return references;
        }
        for (int index = 0; index < array.size(); index++) {
            JsonNode node = array.get(index);
            String path = "/validation_refs/" + index;
            if (!requireObjectValue(node, path, diagnostics)) {
                continue;
            }
            rejectUnknownFields(node, VALIDATION_FIELDS, path, diagnostics);
            String resultDigest = requiredText(node, "result_digest", path, diagnostics);
            validateDigest(resultDigest, path + "/result_digest", null, diagnostics);
            references.add(new ProjectManifest.ValidationRef(
                    requiredText(node, "validation_run_id", path, diagnostics),
                    requiredText(node, "validator_version", path, diagnostics),
                    requiredText(node, "profile_version", path, diagnostics),
                    resultDigest
            ));
        }
        return references;
    }

    private ProjectManifest.@Nullable Provenance decodeProvenance(
            @Nullable JsonNode node,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        if (node == null || !node.isObject()) {
            return null;
        }
        rejectUnknownFields(node, PROVENANCE_FIELDS, "/provenance", diagnostics);
        List<String> sourceRefs = null;
        JsonNode sourceRefNodes = node.get("source_refs");
        if (sourceRefNodes != null) {
            if (!sourceRefNodes.isArray()) {
                error(diagnostics, "invalid_type", "/provenance/source_refs", null,
                        "source_refs must be an array of non-empty strings.",
                        "Supply source references as a JSON array or omit the optional field.");
            } else {
                sourceRefs = new ArrayList<>();
                for (int index = 0; index < sourceRefNodes.size(); index++) {
                    JsonNode sourceRef = sourceRefNodes.get(index);
                    String path = "/provenance/source_refs/" + index;
                    if (!sourceRef.isTextual() || sourceRef.textValue().isBlank()) {
                        error(diagnostics, "invalid_reference", path, null,
                                "Source reference must be a non-empty string.",
                                "Supply an exact non-empty source reference.");
                    } else {
                        sourceRefs.add(sourceRef.textValue());
                    }
                }
            }
        }
        return new ProjectManifest.Provenance(
                requiredText(node, "created_by", "/provenance", diagnostics),
                sourceRefs,
                optionalText(node, "change_request", "/provenance", false, diagnostics)
        );
    }

    private void validateArtifacts(
            List<ProjectManifest.Artifact> artifacts,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        Set<String> identities = new HashSet<>();
        for (int index = 0; index < artifacts.size(); index++) {
            ProjectManifest.Artifact artifact = artifacts.get(index);
            if (!identities.add(artifact.artifactId())) {
                error(diagnostics, "duplicate_artifact_reference", "/artifacts/" + index + "/artifact_id",
                        artifact.artifactId(),
                        "Artifact identity is declared more than once: " + artifact.artifactId() + ".",
                        "Declare exactly one immutable revision for each artifact identity.");
            }
        }
    }

    private void validateStages(
            List<ProjectManifest.Stage> stages,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        Set<String> identities = new HashSet<>();
        for (int index = 0; index < stages.size(); index++) {
            ProjectManifest.Stage stage = stages.get(index);
            if (!identities.add(stage.stageId())) {
                error(diagnostics, "duplicate_stage_reference", "/stages/" + index + "/stage_id", stage.stageId(),
                        "Stage is declared more than once: " + stage.stageId() + ".",
                        "Declare each stage at most once.");
            }
            if (stage.applicability() == ProjectManifest.Applicability.NOT_APPLICABLE
                    && (stage.rationale() == null || stage.rationale().isBlank())) {
                error(diagnostics, "not_applicable_rationale_required", "/stages/" + index + "/rationale",
                        stage.stageId(), "A not_applicable stage requires a non-empty rationale.",
                        "Explain why this stage does not apply to the project.");
            }
        }
    }

    private void validateDependencies(
            ProjectManifest manifest,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        Map<String, ProjectManifest.Artifact> artifactsByRevision = new LinkedHashMap<>();
        for (ProjectManifest.Artifact artifact : manifest.artifacts()) {
            artifactsByRevision.putIfAbsent(artifact.revisionKey(), artifact);
        }
        Map<String, List<String>> adjacency = new LinkedHashMap<>();
        Map<EdgeEndpoints, Integer> edgeIndexes = new HashMap<>();
        Set<DependencyKey> dependencyKeys = new HashSet<>();
        for (int index = 0; index < manifest.dependencies().size(); index++) {
            ProjectManifest.Dependency dependency = manifest.dependencies().get(index);
            String path = "/dependencies/" + index;
            if (!dependencyKeys.add(new DependencyKey(dependency.from(), dependency.to(), dependency.relation()))) {
                error(diagnostics, "duplicate_dependency_reference", path, dependency.from(),
                        "Dependency is declared more than once: " + dependency.from() + " -> " + dependency.to()
                                + " (" + dependency.relation().wireValue() + ").",
                        "Remove the duplicate dependency edge.");
            }
            ArtifactRevisionRef from = resolveReference(
                    dependency.from(), path + "/from", artifactsByRevision, diagnostics);
            ArtifactRevisionRef to = resolveReference(
                    dependency.to(), path + "/to", artifactsByRevision, diagnostics);
            if (from != null && to != null) {
                adjacency.computeIfAbsent(dependency.from(), ignored -> new ArrayList<>()).add(dependency.to());
                edgeIndexes.putIfAbsent(new EdgeEndpoints(dependency.from(), dependency.to()), index);
            }
        }
        adjacency.values().forEach(edges -> edges.sort(Comparator.naturalOrder()));
        Cycle cycle = findCycle(artifactsByRevision.keySet(), adjacency, edgeIndexes);
        if (cycle != null) {
            error(diagnostics, "dependency_cycle", "/dependencies/" + cycle.edgeIndex() + "/to", null,
                    "Dependency cycle detected: " + String.join(" -> ", cycle.members()) + ".",
                    "Remove or redirect an edge in the reported cycle.");
        }
    }

    private @Nullable ArtifactRevisionRef resolveReference(
            String reference,
            String path,
            Map<String, ProjectManifest.Artifact> artifactsByRevision,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        int separator = reference.lastIndexOf('@');
        if (separator <= 0 || separator == reference.length() - 1) {
            malformedDependencyReference(reference, path, diagnostics);
            return null;
        }
        String revision = reference.substring(separator + 1);
        if (!revision.chars().allMatch(character -> character >= '0' && character <= '9')
                || (revision.length() > 1 && revision.startsWith("0"))) {
            malformedDependencyReference(reference, path, diagnostics);
            return null;
        }
        final long parsedRevision;
        try {
            parsedRevision = Long.parseLong(revision);
        } catch (NumberFormatException ex) {
            malformedDependencyReference(reference, path, diagnostics);
            return null;
        }
        if (parsedRevision <= 0) {
            malformedDependencyReference(reference, path, diagnostics);
            return null;
        }
        if (!artifactsByRevision.containsKey(reference)) {
            error(diagnostics, "missing_dependency_reference", path, reference,
                    "Dependency endpoint does not match a declared exact artifact revision: " + reference + ".",
                    "Declare the referenced artifact identity and exact revision in artifacts[].");
            return null;
        }
        return new ArtifactRevisionRef(reference.substring(0, separator), parsedRevision);
    }

    private void malformedDependencyReference(
            String reference,
            String path,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        error(diagnostics, "malformed_dependency_reference", path, reference,
                "Dependency reference must use artifact_id@positive_artifact_revision: " + reference + ".",
                "Pin the exact declared artifact identity and positive integer revision without aliases.");
    }

    private @Nullable Cycle findCycle(
            Set<String> nodes,
            Map<String, List<String>> adjacency,
            Map<EdgeEndpoints, Integer> edgeIndexes
    ) {
        Map<String, Visit> visits = new HashMap<>();
        List<String> sortedNodes = nodes.stream().sorted().toList();
        for (String root : sortedNodes) {
            if (visits.containsKey(root)) {
                continue;
            }
            List<String> stack = new ArrayList<>();
            List<Iterator<String>> frames = new ArrayList<>();
            Map<String, Integer> positions = new HashMap<>();
            visits.put(root, Visit.VISITING);
            positions.put(root, 0);
            stack.add(root);
            frames.add(adjacency.getOrDefault(root, List.of()).iterator());
            while (!frames.isEmpty()) {
                Iterator<String> edges = frames.get(frames.size() - 1);
                if (!edges.hasNext()) {
                    String completed = stack.remove(stack.size() - 1);
                    frames.remove(frames.size() - 1);
                    positions.remove(completed);
                    visits.put(completed, Visit.VISITED);
                    continue;
                }
                String next = edges.next();
                if (visits.get(next) == Visit.VISITING) {
                    List<String> members = new ArrayList<>(stack.subList(positions.get(next), stack.size()));
                    members.add(next);
                    String from = stack.get(stack.size() - 1);
                    return new Cycle(members, edgeIndexes.get(new EdgeEndpoints(from, next)));
                }
                if (!visits.containsKey(next)) {
                    visits.put(next, Visit.VISITING);
                    positions.put(next, stack.size());
                    stack.add(next);
                    frames.add(adjacency.getOrDefault(next, List.of()).iterator());
                }
            }
        }
        return null;
    }

    private void validateValidationRefs(
            List<ProjectManifest.ValidationRef> references,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        Set<String> runIds = new HashSet<>();
        for (int index = 0; index < references.size(); index++) {
            String runId = references.get(index).validationRunId();
            if (!runIds.add(runId)) {
                error(diagnostics, "duplicate_validation_reference", "/validation_refs/" + index
                                + "/validation_run_id", runId,
                        "Validation run is referenced more than once: " + runId + ".",
                        "Reference each immutable validation run at most once.");
            }
        }
    }

    private void validateProvenance(
            @Nullable String actorId,
            ProjectManifest.Provenance provenance,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        if (actorId == null || actorId.isBlank()) {
            error(diagnostics, "actor_required", "/provenance/created_by", provenance.createdBy(),
                    "A verified actor identity is required to validate provenance.created_by.",
                    "Derive the actor from authenticated calling context and retry.");
        } else if (!actorId.equals(provenance.createdBy())) {
            error(diagnostics, "provenance_creator_mismatch", "/provenance/created_by", provenance.createdBy(),
                    "provenance.created_by does not match the verified actor identity.",
                    "Set created_by to the authenticated actor; do not assert authorship for another identity.");
        }
    }

    private void validateOntologyModules(
            @Nullable String tenantId,
            List<ProjectManifest.OntologyModule> modules,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        boolean tenantValid = tenantId != null && !tenantId.isBlank();
        if (!tenantValid) {
            error(diagnostics, "tenant_required", "", null,
                    "A verified tenant identity is required for exact ontology release resolution.",
                    "Resolve the tenant from authenticated calling context; do not supply a tenant fallback.");
        }
        Set<String> definitionIds = new HashSet<>();
        Set<String> releaseIds = new HashSet<>();
        for (int index = 0; index < modules.size(); index++) {
            ProjectManifest.OntologyModule module = modules.get(index);
            String path = "/ontology_modules/" + index;
            if (!definitionIds.add(module.ontologyDefinitionId())) {
                error(diagnostics, "duplicate_ontology_module", path + "/ontology_definition_id",
                        module.ontologyDefinitionId(),
                        "Ontology definition is declared more than once: " + module.ontologyDefinitionId() + ".",
                        "Pin exactly one immutable release for each ontology definition in the project.");
            }
            if (!releaseIds.add(module.ontologyReleaseId())) {
                error(diagnostics, "duplicate_ontology_release_reference", path + "/ontology_release_id",
                        module.ontologyReleaseId(),
                        "Ontology release is referenced more than once: " + module.ontologyReleaseId() + ".",
                        "Remove the duplicate ontology release reference.");
            }
            if (!tenantValid) {
                continue;
            }
            Optional<OntologyVersion> resolved = metadataRepository.findByReleaseId(
                    tenantId, module.ontologyReleaseId());
            if (resolved.isEmpty() || !tenantId.equals(resolved.get().tenantId())) {
                error(diagnostics, "ontology_release_not_found", path + "/ontology_release_id",
                        module.ontologyDefinitionId(),
                        "Exact ontology release is unavailable in the verified tenant: "
                                + module.ontologyReleaseId() + ".",
                        "Select an immutable ontology release available to the same tenant.");
                continue;
            }
            OntologyVersion release = resolved.get();
            if (!module.ontologyReleaseId().equals(release.releaseId())
                    || !module.ontologyDefinitionId().equals(release.ontologyId())) {
                error(diagnostics, "ontology_release_identity_mismatch", path, module.ontologyDefinitionId(),
                        "Resolved ontology release identity does not match the declared definition and release.",
                        "Correct ontology_definition_id and ontology_release_id to identify one exact release.");
            }
            if (release.releaseDigest() == null) {
                error(diagnostics, "ontology_release_digest_unavailable", path + "/ontology_release_digest",
                        module.ontologyDefinitionId(),
                        "Resolved legacy ontology release has no immutable release digest.",
                        "Select a release with an established ontology-release-v1 digest.");
            } else if (!module.ontologyReleaseDigest().equals("sha256:" + release.releaseDigest())) {
                error(diagnostics, "ontology_release_digest_mismatch", path + "/ontology_release_digest",
                        module.ontologyDefinitionId(),
                        "Declared ontology release digest does not match the resolved immutable release.",
                        "Pin the exact digest returned by Syntology for the selected ontology release.");
            }
        }
    }

    private void validateDigest(
            @Nullable String digest,
            String path,
            @Nullable String artifactId,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        if (digest != null && !SHA_256.matcher(digest).matches()) {
            error(diagnostics, "invalid_digest", path, artifactId,
                    "Digest must use sha256: followed by 64 lowercase hexadecimal characters.",
                    "Supply the content digest in sha256:<lowercase-hex> form.");
        }
    }

    private int requiredInt(
            JsonNode object,
            String field,
            String path,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        JsonNode value = requiredValue(object, field, path, diagnostics);
        if (value == null) {
            return 0;
        }
        String fieldPath = path + "/" + field;
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            error(diagnostics, "invalid_type", fieldPath, null,
                    field + " must be a supported integer.", "Supply an integer without a fraction or exponent.");
            return 0;
        }
        return value.intValue();
    }

    private long requiredRevision(
            JsonNode object,
            String field,
            String path,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        JsonNode value = requiredValue(object, field, path, diagnostics);
        if (value == null) {
            return 0;
        }
        String fieldPath = path + "/" + field;
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {
            error(diagnostics, "invalid_revision", fieldPath, null,
                    field + " must be a positive integer representable as a signed 64-bit value.",
                    "Pin an exact positive integer revision; floating aliases and fractional values are invalid.");
            return 0;
        }
        return value.longValue();
    }

    private @Nullable String requiredText(
            JsonNode object,
            String field,
            String path,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        JsonNode value = requiredValue(object, field, path, diagnostics);
        if (value == null) {
            return null;
        }
        if (!value.isTextual() || value.textValue().isBlank()) {
            error(diagnostics, "invalid_text", path + "/" + field, null,
                    field + " must be a non-empty string.", "Supply a non-empty string.");
            return null;
        }
        return value.textValue();
    }

    private @Nullable String optionalText(
            JsonNode object,
            String field,
            String path,
            boolean allowBlank,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        JsonNode value = object.get(field);
        if (value == null) {
            return null;
        }
        if (!value.isTextual() || (!allowBlank && value.textValue().isBlank())) {
            error(diagnostics, "invalid_text", path + "/" + field, null,
                    field + (allowBlank ? " must be a string." : " must be a non-empty string when present."),
                    allowBlank ? "Supply a string or omit the optional field."
                            : "Supply a non-empty string or omit the optional field.");
            return null;
        }
        return value.textValue();
    }

    private @Nullable JsonNode requiredValue(
            JsonNode object,
            String field,
            String path,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        JsonNode value = object.get(field);
        if (value == null || value.isNull()) {
            error(diagnostics, "required_field", path + "/" + field, null,
                    "Required field is missing or null: " + field + ".",
                    "Supply the required Project Manifest v1 field.");
            return null;
        }
        return value;
    }

    private void requireArray(
            JsonNode object,
            String field,
            String path,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        JsonNode value = requiredValue(object, field, path, diagnostics);
        if (value != null && !value.isArray()) {
            error(diagnostics, "invalid_type", path + "/" + field, null,
                    field + " must be an array.", "Supply the field as a JSON array.");
        }
    }

    private void requireObject(
            JsonNode object,
            String field,
            String path,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        JsonNode value = requiredValue(object, field, path, diagnostics);
        if (value != null && !value.isObject()) {
            error(diagnostics, "invalid_type", path + "/" + field, null,
                    field + " must be an object.", "Supply the field as a JSON object.");
        }
    }

    private boolean requireObjectValue(
            JsonNode value,
            String path,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        if (value.isObject()) {
            return true;
        }
        error(diagnostics, "invalid_type", path, null,
                "Array entry must be a JSON object.", "Supply the entry using its Project Manifest v1 object shape.");
        return false;
    }

    private void rejectUnknownFields(
            JsonNode object,
            Set<String> allowedFields,
            String path,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        List<String> fields = new ArrayList<>();
        object.fieldNames().forEachRemaining(fields::add);
        fields.sort(Comparator.naturalOrder());
        for (String field : fields) {
            if (!allowedFields.contains(field)) {
                error(diagnostics, "unsupported_field", path + "/" + escapeJsonPointer(field), null,
                        "Field is not defined by Project Manifest v1: " + field + ".",
                        "Remove the unsupported field; v1 does not infer or silently preserve unspecified semantics.");
            }
        }
    }

    private boolean hasValidUnicode(
            JsonNode node,
            String path,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        if (node.isObject()) {
            List<String> fields = new ArrayList<>();
            node.fieldNames().forEachRemaining(fields::add);
            for (String field : fields) {
                if (!validUnicode(field)) {
                    error(diagnostics, "malformed_unicode", path, null,
                            "JSON object key contains an unpaired surrogate or Unicode noncharacter.",
                            "Supply well-formed Unicode strings as required by RFC 8785 and I-JSON.");
                    return false;
                }
                if (!hasValidUnicode(node.get(field), path + "/" + escapeJsonPointer(field), diagnostics)) {
                    return false;
                }
            }
        } else if (node.isArray()) {
            for (int index = 0; index < node.size(); index++) {
                if (!hasValidUnicode(node.get(index), path + "/" + index, diagnostics)) {
                    return false;
                }
            }
        } else if (node.isTextual() && !validUnicode(node.textValue())) {
            error(diagnostics, "malformed_unicode", path, null,
                    "JSON string contains an unpaired surrogate or Unicode noncharacter.",
                    "Supply well-formed Unicode strings as required by RFC 8785 and I-JSON.");
            return false;
        }
        return true;
    }

    private boolean validUnicode(String value) {
        for (int index = 0; index < value.length();) {
            int codePoint = value.codePointAt(index);
            if (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE) {
                return false;
            }
            if ((codePoint >= 0xFDD0 && codePoint <= 0xFDEF) || (codePoint & 0xFFFF) >= 0xFFFE) {
                return false;
            }
            index += Character.charCount(codePoint);
        }
        return true;
    }

    private String escapeJsonPointer(String value) {
        return value.replace("~", "~0").replace("/", "~1");
    }

    private void error(
            List<ProjectManifestValidationResult.Diagnostic> diagnostics,
            String code,
            String path,
            @Nullable String artifactId,
            String message,
            String remediation
    ) {
        diagnostics.add(ProjectManifestValidationResult.Diagnostic.error(
                code, path, artifactId, message, remediation));
    }

    private record DecodedManifest(JsonNode json, ProjectManifest manifest) {
    }

    private record ArtifactRevisionRef(String artifactId, long revision) {
    }

    private record DependencyKey(
            String from,
            String to,
            ProjectManifest.DependencyRelation relation
    ) {
    }

    private record EdgeEndpoints(String from, String to) {
    }

    private record Cycle(List<String> members, int edgeIndex) {
    }

    private enum Visit {
        VISITING,
        VISITED
    }
}
