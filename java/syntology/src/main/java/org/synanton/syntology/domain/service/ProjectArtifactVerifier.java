package org.synanton.syntology.domain.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;
import org.synanton.syntology.domain.model.project.ProjectManifest;
import org.synanton.syntology.domain.model.project.ProjectManifestValidationResult;
import org.synanton.syntology.domain.model.project.ProjectRevision;
import org.synanton.syntology.domain.port.out.ProjectRepository;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Verifies immutable artifact bytes and computes deterministic validation-input freshness. */
@Service
public class ProjectArtifactVerifier {
    static final String RULESET_VERSION = "project-manifest-v1";
    private static final String DEPENDENCY_CONTRACT_VERSION = "project-dependencies-v1";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ProjectRepository projectRepository;
    private final ProjectManifestDigest manifestDigest;
    private final SemanticArtifactContractValidator semanticValidator;

    public ProjectArtifactVerifier(
            ProjectRepository projectRepository,
            ProjectManifestDigest manifestDigest,
            SemanticArtifactContractValidator semanticValidator
    ) {
        this.projectRepository = projectRepository;
        this.manifestDigest = manifestDigest;
        this.semanticValidator = semanticValidator;
    }

    String verifyAndFingerprint(ProjectRevision revision) {
        try {
            JsonNode manifest = MAPPER.readTree(revision.manifestJson());
            ArrayNode artifactInputs = MAPPER.createArrayNode();
            List<ProjectManifestValidationResult.Diagnostic> diagnostics = new ArrayList<>();
            for (JsonNode artifact : manifest.withArray("artifacts")) {
                verifyArtifact(revision, artifact, artifactInputs, diagnostics);
            }
            if (!diagnostics.isEmpty()) {
                throw new ProjectValidationException("Artifact availability verification failed", diagnostics);
            }
            List<JsonNode> sortedInputs = new ArrayList<>();
            artifactInputs.forEach(sortedInputs::add);
            sortedInputs.sort(Comparator.comparing(node -> node.get("artifact_id").asText()));
            ArrayNode sortedArtifactInputs = MAPPER.createArrayNode();
            sortedInputs.forEach(sortedArtifactInputs::add);
            ObjectNode fingerprint = MAPPER.createObjectNode();
            fingerprint.set("artifact_inputs", sortedArtifactInputs);
            fingerprint.put("dependency_contract_version", DEPENDENCY_CONTRACT_VERSION);
            fingerprint.set("dependency_edges", sortedDependencies(manifest.withArray("dependencies")));
            fingerprint.put("ruleset_version", RULESET_VERSION);
            return "sha256:" + OntologyDigest.sha256(manifestDigest.canonicalize(fingerprint)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new IllegalStateException("Stored project revision is not valid JSON", ex);
        }
    }

    private void verifyArtifact(
            ProjectRevision revision,
            JsonNode artifact,
            ArrayNode artifactInputs,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        String artifactId = artifact.get("artifact_id").asText();
        long artifactRevision = artifact.get("artifact_revision").asLong();
        String path = "/artifacts/" + artifactInputs.size();
        projectRepository.findArtifact(revision.tenantId(), revision.projectId(), artifactId, artifactRevision)
                .ifPresentOrElse(stored -> {
                    String actualDigest = "sha256:" + OntologyDigest.sha256(stored.content());
                    if (!actualDigest.equals(stored.contentDigest())
                            || !actualDigest.equals(artifact.get("content_digest").asText())) {
                        diagnostics.add(error("artifact_digest_mismatch", path, artifactId,
                                "Artifact content digest does not match immutable stored content.",
                                "Pin the digest of the exact immutable artifact bytes."));
                    }
                    if (!stored.artifactKind().wireValue().equals(artifact.get("artifact_kind").asText())
                            || !stored.mediaType().equals(artifact.get("media_type").asText())
                            || !stored.provenanceRef().equals(artifact.get("provenance_ref").asText())
                            || !java.util.Objects.equals(stored.profileId(),
                                    artifact.has("profile_id") ? artifact.get("profile_id").asText() : null)) {
                        diagnostics.add(error("artifact_descriptor_mismatch", path, artifactId,
                                "Artifact descriptor differs from the immutable stored revision.",
                                "Match artifact kind, media type, profile, and provenance to the stored revision."));
                    }
                    diagnostics.addAll(semanticValidator.validate(
                            stored.artifactKind(), stored.profileId(), stored.content(),
                            path, artifactId));
                    ObjectNode input = artifactInputs.addObject();
                    input.put("artifact_id", artifactId + "@" + artifactRevision);
                    input.put("content_digest", actualDigest);
                    semanticValidator.contractVersion(stored.profileId())
                            .ifPresent(version -> input.put("semantic_contract_version", version));
                }, () -> diagnostics.add(error("artifact_unavailable", path, artifactId,
                        "Exact artifact revision is unavailable: " + artifactId + "@" + artifactRevision + ".",
                        "Register the immutable artifact content before creating the project revision.")));
    }

    private ArrayNode sortedDependencies(ArrayNode dependencies) {
        List<JsonNode> sorted = new ArrayList<>();
        dependencies.forEach(sorted::add);
        sorted.sort(Comparator.comparing((JsonNode edge) -> edge.get("from").asText())
                .thenComparing(edge -> edge.get("to").asText())
                .thenComparing(edge -> edge.get("relation").asText()));
        ArrayNode result = MAPPER.createArrayNode();
        sorted.forEach(result::add);
        return result;
    }

    private ProjectManifestValidationResult.Diagnostic error(
            String code, String path, String artifactId, String message, String remediation) {
        return ProjectManifestValidationResult.Diagnostic.error(code, path, artifactId, message, remediation);
    }
}
