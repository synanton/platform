package org.synanton.syntology.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.synanton.common.jwt.SubjectAssertion;
import org.synanton.common.tenant.TenantContext;
import org.synanton.syntology.app.SyntologyApplication;
import org.synanton.syntology.domain.model.project.ProjectArtifact;
import org.synanton.syntology.domain.model.project.ProjectManifest;
import org.synanton.syntology.domain.model.project.ProjectRelease;
import org.synanton.syntology.domain.model.project.ProjectRevision;
import org.synanton.syntology.domain.model.project.ProjectValidationRun;
import org.synanton.syntology.domain.service.ProjectManifestValidator;
import org.synanton.syntology.domain.service.ProjectReleaseService;
import org.synanton.syntology.domain.service.ProjectService;
import org.synanton.syntology.domain.service.ProjectValidationException;
import org.synanton.syntology.domain.service.ProjectValidationService;
import org.synanton.syntology.domain.service.SemanticArtifactContractValidator;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(classes = SyntologyApplication.class, properties = "syntology.auth.enabled=true")
@ActiveProfiles("test")
class SemanticArtifactContractIntegrationTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String TENANT = "semantic-contract-tenant";
    private static final String ACTOR = "actor:semantic-author";

    @Autowired
    private ProjectService projectService;
    @Autowired
    private ProjectValidationService validationService;
    @Autowired
    private ProjectReleaseService releaseService;
    @Autowired
    private ProjectManifestValidator manifestValidator;

    @AfterEach
    void clearContext() {
        TenantContext.clear();
    }

    @Test
    void semanticFixturesPinExactArtifactsManifestDigestRevisionValidationAndRelease()
            throws Exception {
        actor();
        String projectId = "project:semantic-" + UUID.randomUUID();
        projectService.createProject(projectId);
        List<ArtifactInput> inputs = List.of(
                new ArtifactInput("taxonomy:insurance-policy", ProjectManifest.ArtifactKind.TAXONOMY,
                        SemanticArtifactContractValidator.TAXONOMY_PROFILE, "taxonomy-hierarchy.json"),
                new ArtifactInput("thesaurus:insurance-policy", ProjectManifest.ArtifactKind.THESAURUS,
                        SemanticArtifactContractValidator.THESAURUS_PROFILE,
                        "thesaurus-associations-collections.json"),
                new ArtifactInput("mapping-set:policy-crosswalk", ProjectManifest.ArtifactKind.THESAURUS,
                        SemanticArtifactContractValidator.MAPPING_SET_PROFILE, "typed-mappings.json"),
                new ArtifactInput("ontology:insurance-core", ProjectManifest.ArtifactKind.ONTOLOGY_MODULE,
                        SemanticArtifactContractValidator.SCHEMA_ASSERTIONS_PROFILE,
                        "schema-assertions.json"),
                new ArtifactInput("graph-context:policy-claims", ProjectManifest.ArtifactKind.GRAPH_CONTEXT,
                        SemanticArtifactContractValidator.INSTANCE_EVIDENCE_PROFILE,
                        "instance-evidence-assertions.json"),
                new ArtifactInput("vocabulary:legacy-opaque",
                        ProjectManifest.ArtifactKind.CONTROLLED_VOCABULARY,
                        "vocabulary-profile-v1", null));
        List<ProjectArtifact> artifacts = new ArrayList<>();
        for (ArtifactInput input : inputs) {
            byte[] content = input.fixture() == null
                    ? "{\"terms\":[]}".getBytes(StandardCharsets.UTF_8) : bytes(input.fixture());
            ProjectArtifact artifact = projectService.createArtifact(
                    projectId, input.artifactId(), input.kind(), 1, "application/json",
                    input.profileId(), "provenance:" + input.artifactId() + ":1", content);
            assertThat(artifact.artifactKind()).isEqualTo(input.kind());
            assertThat(artifact.content()).isEqualTo(content);
            artifacts.add(artifact);
        }
        String manifest = manifestJson(projectId, 1, artifacts);
        ProjectRevision revision = projectService.createRevision(projectId, 0, manifest);
        assertThat(revision.manifestDigest()).startsWith("sha256:");
        assertThat(revision.manifestDigest()).isEqualTo(
                manifestValidator.generateDigest(TENANT, ACTOR, manifest).computedDigest());
        assertThat(validationService.evaluateEligibility(projectId, 1).eligible()).isFalse();

        ProjectValidationRun run = validationService.validate(projectId, 1);
        assertThat(run.outcome()).isEqualTo(ProjectValidationRun.SUCCESS);
        assertThat(run.manifestDigest()).isEqualTo(revision.manifestDigest());
        assertThat(validationService.validate(projectId, 1)).isEqualTo(run);
        assertThat(validationService.evaluateEligibility(projectId, 1).eligible()).isTrue();
        ProjectRelease release = releaseService.createRelease(projectId, 1, revision.manifestDigest());
        assertThat(release.manifestDigest()).isEqualTo(revision.manifestDigest());

        JsonNode releaseManifest = MAPPER.readTree(release.manifestJson());
        assertThat(releaseManifest.path("artifacts")).hasSize(inputs.size());
        for (ProjectArtifact artifact : artifacts) {
            JsonNode pinned = releaseManifest.path("artifacts").findParents("artifact_id").stream()
                    .filter(parent -> parent.path("artifact_id").asText().equals(artifact.artifactId()))
                    .findFirst().orElseThrow();
            assertThat(pinned.path("artifact_revision").asLong()).isEqualTo(1);
            assertThat(pinned.path("content_digest").asText()).isEqualTo(artifact.contentDigest());
            assertThat(pinned.path("artifact_kind").asText())
                    .isEqualTo(artifact.artifactKind().wireValue());
            assertThat(pinned.path("profile_id").asText()).isEqualTo(artifact.profileId());
        }

        ProjectArtifact revisionTwo = projectService.createArtifact(
                projectId, "taxonomy:insurance-policy", ProjectManifest.ArtifactKind.TAXONOMY, 2,
                "application/json", SemanticArtifactContractValidator.TAXONOMY_PROFILE,
                "provenance:taxonomy:insurance-policy:2",
                taxonomyRevisionTwo());
        assertThat(revisionTwo.contentDigest()).isNotEqualTo(artifacts.get(0).contentDigest());
        assertThat(releaseService.getRelease(projectId, release.releaseId()).manifestJson())
                .isEqualTo(release.manifestJson());
        assertThat(validationService.evaluateEligibility(projectId, 1).eligible()).isTrue();

        ObjectNode tampered = (ObjectNode) MAPPER.readTree(manifest);
        tampered.put("project_revision", 2);
        ((ObjectNode) tampered.withArray("artifacts").get(0)).put("content_digest",
                "sha256:" + "f".repeat(64));
        tampered.put("manifest_digest", manifestValidator.generateDigest(
                TENANT, ACTOR, MAPPER.writeValueAsString(tampered)).computedDigest());
        assertThatThrownBy(() -> projectService.createRevision(
                projectId, 1, MAPPER.writeValueAsString(tampered)))
                .isInstanceOfSatisfying(ProjectValidationException.class, failure ->
                        assertThat(failure.diagnostics())
                                .extracting(diagnostic -> diagnostic.code())
                                .contains("artifact_digest_mismatch"));
        assertThat(projectService.getRevision(projectId, 1).manifestDigest())
                .isEqualTo(revision.manifestDigest());
        assertThat(releaseService.getRelease(projectId, release.releaseId()).manifestJson())
                .isEqualTo(release.manifestJson());
    }

    @Test
    void malformedSemanticPayloadFailsPinnedRevisionValidationWithoutWrites() throws Exception {
        actor();
        String projectId = "project:semantic-invalid-" + UUID.randomUUID();
        projectService.createProject(projectId);
        byte[] invalidTaxonomy = bytes("taxonomy-hierarchy-invalid-subclass.json");
        ProjectArtifact artifact = projectService.createArtifact(
                projectId, "taxonomy:invalid", ProjectManifest.ArtifactKind.TAXONOMY, 1,
                "application/json", SemanticArtifactContractValidator.TAXONOMY_PROFILE,
                "provenance:taxonomy:invalid:1", invalidTaxonomy);
        String manifest = manifestJson(projectId, 1, List.of(artifact));
        assertThatThrownBy(() -> projectService.createRevision(projectId, 0, manifest))
                .isInstanceOfSatisfying(ProjectValidationException.class, failure ->
                        assertThat(failure.diagnostics())
                                .extracting(diagnostic -> diagnostic.code())
                                .contains("semantic_unsupported_relation_type"));
        assertThat(projectService.getProject(projectId).currentRevision()).isZero();
    }

    private String manifestJson(String projectId, long revision, List<ProjectArtifact> artifacts)
            throws Exception {
        ObjectNode manifest = (ObjectNode) MAPPER.readTree(bytes("valid-project.json"));
        manifest.put("project_id", projectId);
        manifest.put("project_revision", revision);
        ((ObjectNode) manifest.get("provenance")).put("created_by", ACTOR);
        ArrayNode artifactNodes = manifest.putArray("artifacts");
        for (ProjectArtifact artifact : artifacts) {
            ObjectNode node = artifactNodes.addObject();
            node.put("artifact_id", artifact.artifactId());
            node.put("artifact_kind", artifact.artifactKind().wireValue());
            node.put("artifact_revision", artifact.artifactRevision());
            node.put("content_digest", artifact.contentDigest());
            node.put("media_type", artifact.mediaType());
            if (artifact.profileId() != null) {
                node.put("profile_id", artifact.profileId());
            }
            node.put("provenance_ref", artifact.provenanceRef());
        }
        manifest.withArray("dependencies").removeAll();
        manifest.withArray("validation_refs").removeAll();
        manifest.withArray("ontology_modules").removeAll();
        String withoutDigest = MAPPER.writeValueAsString(manifest);
        var generated = manifestValidator.generateDigest(TENANT, ACTOR, withoutDigest);
        assertThat(generated.valid()).as(generated.diagnostics().toString()).isTrue();
        manifest.put("manifest_digest", generated.computedDigest());
        return MAPPER.writeValueAsString(manifest);
    }

    private byte[] taxonomyRevisionTwo() throws IOException {
        ObjectNode taxonomy = (ObjectNode) MAPPER.readTree(bytes("taxonomy-hierarchy.json"));
        taxonomy.put("taxonomy_id", "taxonomy:insurance-policy-v2");
        return MAPPER.writeValueAsBytes(taxonomy);
    }

    private byte[] bytes(String fixture) throws IOException {
        InputStream input = getClass().getResourceAsStream("/semantic-artifacts/v1/" + fixture);
        if (input == null) {
            input = getClass().getResourceAsStream("/project-manifests/v1/" + fixture);
        }
        if (input == null) {
            throw new IllegalStateException("Missing fixture: " + fixture);
        }
        try (InputStream stream = input) {
            return stream.readAllBytes();
        }
    }

    private static void actor() {
        TenantContext.clear();
        TenantContext.set(new SubjectAssertion(ACTOR, 1, List.of(), TENANT,
                Instant.parse("2030-01-01T00:00:00Z")));
    }

    private record ArtifactInput(
            String artifactId,
            ProjectManifest.ArtifactKind kind,
            String profileId,
            String fixture
    ) {
    }
}
