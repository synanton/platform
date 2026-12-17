package org.synanton.syntology.domain.model.project;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Explicit Ontology Pipeline Project Manifest v1 package index. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProjectManifest(
        int manifestVersion,
        String projectId,
        long projectRevision,
        String projectProfile,
        List<Artifact> artifacts,
        List<Stage> stages,
        List<Dependency> dependencies,
        List<OntologyModule> ontologyModules,
        List<ValidationRef> validationRefs,
        Provenance provenance,
        @Nullable String manifestDigest
) {
    public static final int SUPPORTED_VERSION = 1;

    public ProjectManifest {
        artifacts = List.copyOf(artifacts);
        stages = List.copyOf(stages);
        dependencies = List.copyOf(dependencies);
        ontologyModules = List.copyOf(ontologyModules);
        validationRefs = List.copyOf(validationRefs);
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Artifact(
            String artifactId,
            ArtifactKind artifactKind,
            long artifactRevision,
            String contentDigest,
            String mediaType,
            @Nullable String profileId,
            String provenanceRef
    ) {
        public String revisionKey() {
            return artifactId + "@" + artifactRevision;
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Stage(
            String stageId,
            Applicability applicability,
            @Nullable String rationale
    ) {
    }

    public record Dependency(
            String from,
            String to,
            DependencyRelation relation
    ) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record OntologyModule(
            String ontologyDefinitionId,
            String ontologyReleaseId,
            String ontologyReleaseDigest
    ) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ValidationRef(
            String validationRunId,
            String validatorVersion,
            String profileVersion,
            String resultDigest
    ) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Provenance(
            String createdBy,
            @Nullable List<String> sourceRefs,
            @Nullable String changeRequest
    ) {
        public Provenance {
            sourceRefs = sourceRefs == null ? null : List.copyOf(sourceRefs);
        }
    }

    public enum ArtifactKind {
        CONTROLLED_VOCABULARY("controlled_vocabulary"),
        METADATA_PROFILE("metadata_profile"),
        CONCEPT_SCHEME("concept_scheme"),
        TAXONOMY("taxonomy"),
        THESAURUS("thesaurus"),
        ONTOLOGY_MODULE("ontology_module"),
        GRAPH_CONTEXT("graph_context");

        private final String wireValue;

        ArtifactKind(String wireValue) {
            this.wireValue = wireValue;
        }

        @JsonValue
        public String wireValue() {
            return wireValue;
        }

        public static Optional<ArtifactKind> fromWire(String value) {
            return Arrays.stream(values()).filter(kind -> kind.wireValue.equals(value)).findFirst();
        }
    }

    public enum Applicability {
        REQUIRED("required"),
        OPTIONAL("optional"),
        NOT_APPLICABLE("not_applicable");

        private final String wireValue;

        Applicability(String wireValue) {
            this.wireValue = wireValue;
        }

        @JsonValue
        public String wireValue() {
            return wireValue;
        }

        public static Optional<Applicability> fromWire(String value) {
            return Arrays.stream(values()).filter(item -> item.wireValue.equals(value)).findFirst();
        }
    }

    public enum DependencyRelation {
        SEMANTIC_INPUT("semantic-input"),
        CONSTRAINT_INPUT("constraint-input"),
        MAPPING_INPUT("mapping-input"),
        VALIDATION_INPUT("validation-input"),
        PROJECTION_INPUT("projection-input");

        private final String wireValue;

        DependencyRelation(String wireValue) {
            this.wireValue = wireValue;
        }

        @JsonValue
        public String wireValue() {
            return wireValue;
        }

        public static Optional<DependencyRelation> fromWire(String value) {
            return Arrays.stream(values()).filter(item -> item.wireValue.equals(value)).findFirst();
        }
    }
}
