package org.synanton.syntology.domain.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.synanton.syntology.domain.model.project.ProjectArtifact;
import org.synanton.syntology.domain.model.project.ProjectManifest;
import org.synanton.syntology.domain.model.project.ProjectManifestValidationResult;
import org.synanton.syntology.domain.model.project.ProjectManifestValidationResult.Diagnostic;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Deterministic validators for explicitly versioned synthetic semantic artifact payload contracts.
 *
 * <p>Only recognized profile IDs are validated. Existing opaque project artifacts, the HCL
 * ontology compiler path, and all SKOS/RDF/SSSOM formats remain outside this contract.</p>
 */
@org.springframework.stereotype.Component
public class SemanticArtifactContractValidator {
    public static final String VALIDATOR_VERSION = "semantic-artifact-contracts-v1";

    public static final String TAXONOMY_PROFILE = "syntology.taxonomy-contract-v1";
    public static final String THESAURUS_PROFILE = "syntology.thesaurus-contract-v1";
    public static final String MAPPING_SET_PROFILE = "syntology.mapping-set-contract-v1";
    public static final String SCHEMA_ASSERTIONS_PROFILE = "syntology.schema-assertions-contract-v1";
    public static final String INSTANCE_EVIDENCE_PROFILE = "syntology.instance-evidence-contract-v1";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> TAXONOMY_RELATIONS = Set.of(
            "generic_broader", "partitive_broader", "instantial_broader");
    private static final Set<String> MAPPING_PREDICATES = Set.of(
            "exact_match", "close_match", "broad_match", "narrow_match", "related_match");
    private static final Set<String> SCHEMA_PREDICATES = Set.of(
            "subclass_of", "domain", "range", "datatype");
    private static final Set<String> INSTANCE_PREDICATES = Set.of(
            "instance_of", "asserted_relation", "attribute_value");

    public List<ProjectManifestValidationResult.Diagnostic> validate(
            ProjectArtifact artifact, String path) {
        return validate(artifact.artifactKind(), artifact.profileId(), artifact.content(),
                path, artifact.artifactId());
    }

    public List<ProjectManifestValidationResult.Diagnostic> validate(
            ProjectManifest.ArtifactKind kind,
            String profileId,
            byte[] content,
            String path,
            String artifactId
    ) {
        Optional<ProfileContract> contract = contract(profileId);
        if (contract.isEmpty()) {
            return List.of();
        }
        List<ProjectManifestValidationResult.Diagnostic> diagnostics = new ArrayList<>();
        ProfileContract selected = contract.get();
        if (kind != selected.expectedKind()) {
            diagnostics.add(error("semantic_artifact_kind_mismatch", path, artifactId,
                    "Artifact kind " + kind + " is not valid for semantic profile " + profileId + ".",
                    "Use artifact_kind " + selected.expectedKind().wireValue() + " for this profile."));
        }
        JsonNode root = parse(content, path, artifactId, diagnostics);
        if (root == null) {
            return sorted(diagnostics);
        }
        if (!root.isObject()) {
            diagnostics.add(error("semantic_payload_malformed", path + "/content", artifactId,
                    "Semantic artifact payload must be a JSON object.",
                    "Use the versioned JSON object contract for the declared profile."));
            return sorted(diagnostics);
        }
        String declaredVersion = requiredText(
                root, "contract_version", path + "/content", artifactId, diagnostics);
        if (declaredVersion != null && !declaredVersion.equals(profileId)) {
            diagnostics.add(error("semantic_contract_version_mismatch",
                    path + "/content/contract_version", artifactId,
                    "Payload contract_version does not match the artifact profile_id.",
                    "Set contract_version to " + profileId + " or use the matching profile_id."));
        }
        switch (selected.type()) {
            case TAXONOMY -> validateTaxonomy(
                    (com.fasterxml.jackson.databind.node.ObjectNode) root,
                    path + "/content", artifactId, diagnostics);
            case THESAURUS -> validateThesaurus(
                    (com.fasterxml.jackson.databind.node.ObjectNode) root,
                    path + "/content", artifactId, diagnostics);
            case MAPPINGS -> validateMappings(
                    (com.fasterxml.jackson.databind.node.ObjectNode) root,
                    path + "/content", artifactId, diagnostics);
            case SCHEMA_ASSERTIONS -> validateSchemaAssertions(
                    (com.fasterxml.jackson.databind.node.ObjectNode) root,
                    path + "/content", artifactId, diagnostics);
            case INSTANCE_EVIDENCE -> validateInstanceEvidence(
                    (com.fasterxml.jackson.databind.node.ObjectNode) root,
                    path + "/content", artifactId, diagnostics);
        }
        return sorted(diagnostics);
    }

    public Optional<String> contractVersion(String profileId) {
        return contract(profileId).map(ignored -> VALIDATOR_VERSION);
    }

    private void validateTaxonomy(
            com.fasterxml.jackson.databind.node.ObjectNode root,
            String path,
            String artifactId,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        rejectUnknownFields(root, Set.of("contract_version", "taxonomy_id", "relation_direction",
                "concepts", "hierarchy"), path, artifactId, diagnostics);
        requiredText(root, "taxonomy_id", path, artifactId, diagnostics);
        String direction = requiredText(
                root, "relation_direction", path, artifactId, diagnostics);
        if (direction != null && !direction.equals("subject_is_narrower_than_object")) {
            diagnostics.add(error("semantic_unsupported_relation_direction",
                    path + "/relation_direction", artifactId,
                    "Unsupported taxonomy direction: " + direction + ".",
                    "Use subject_is_narrower_than_object."));
        }
        Map<String, Integer> concepts = concepts(root, path, artifactId, diagnostics);
        JsonNode hierarchy = requiredArray(root, "hierarchy", path, artifactId, diagnostics);
        if (hierarchy == null) {
            return;
        }
        if (hierarchy.isEmpty()) {
            diagnostics.add(requiredField(path + "/hierarchy", artifactId, "Taxonomy hierarchy",
                    "Declare at least one typed hierarchy relation."));
        }
        Map<String, Set<String>> graph = new HashMap<>();
        Set<String> seen = new HashSet<>();
        for (int index = 0; index < hierarchy.size(); index++) {
            JsonNode relation = hierarchy.get(index);
            String itemPath = path + "/hierarchy/" + index;
            if (!requireObject(relation, itemPath, artifactId, diagnostics)) {
                continue;
            }
            rejectUnknownFields(relation, Set.of("subject", "object", "relation_type"),
                    itemPath, artifactId, diagnostics);
            String subject = requiredText(relation, "subject", itemPath, artifactId, diagnostics);
            String object = requiredText(relation, "object", itemPath, artifactId, diagnostics);
            String type = requiredText(
                    relation, "relation_type", itemPath, artifactId, diagnostics);
            if (type != null && !TAXONOMY_RELATIONS.contains(type)) {
                diagnostics.add(error("semantic_unsupported_relation_type",
                        itemPath + "/relation_type", artifactId,
                        "Unsupported taxonomy relation_type: " + type + ".",
                        "Use generic_broader, partitive_broader, or instantial_broader; "
                                + "ontology subclass is not taxonomy hierarchy."));
            }
            if (subject != null && !concepts.containsKey(subject)) {
                unknownReference(itemPath + "/subject", artifactId, subject, "concept", diagnostics);
            }
            if (object != null && !concepts.containsKey(object)) {
                unknownReference(itemPath + "/object", artifactId, object, "concept", diagnostics);
            }
            if (subject != null && subject.equals(object)) {
                diagnostics.add(error("semantic_cycle_detected", itemPath, artifactId,
                        "Taxonomy hierarchy relation cannot reference itself.",
                        "Point subject and object at distinct concepts."));
            }
            if (subject != null && object != null
                    && !seen.add(subject + "|" + object + "|" + type)) {
                diagnostics.add(error("semantic_duplicate_id", itemPath, artifactId,
                        "Duplicate taxonomy hierarchy relation.",
                        "Remove the duplicate hierarchy relation."));
            }
            if (subject != null && object != null) {
                graph.computeIfAbsent(subject, ignored -> new TreeSet<>()).add(object);
            }
        }
        reportCycles(graph, path + "/hierarchy", artifactId, diagnostics);
    }

    private void validateThesaurus(
            com.fasterxml.jackson.databind.node.ObjectNode root,
            String path,
            String artifactId,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        rejectUnknownFields(root, Set.of("contract_version", "thesaurus_id", "concepts",
                "associative_relations", "collections"), path, artifactId, diagnostics);
        requiredText(root, "thesaurus_id", path, artifactId, diagnostics);
        Map<String, Integer> concepts = concepts(root, path, artifactId, diagnostics);
        JsonNode associations = requiredArray(
                root, "associative_relations", path, artifactId, diagnostics);
        Set<String> pairs = new HashSet<>();
        Map<String, Integer> reverseIndexes = new HashMap<>();
        if (associations != null) {
            if (associations.isEmpty()) {
                diagnostics.add(requiredField(path + "/associative_relations", artifactId,
                        "Thesaurus associative relations", "Declare at least one related relation."));
            }
            for (int index = 0; index < associations.size(); index++) {
                JsonNode relation = associations.get(index);
                String itemPath = path + "/associative_relations/" + index;
                if (!requireObject(relation, itemPath, artifactId, diagnostics)) {
                    continue;
                }
                rejectUnknownFields(relation, Set.of("subject", "object", "relation_type"),
                        itemPath, artifactId, diagnostics);
                String subject = requiredText(
                        relation, "subject", itemPath, artifactId, diagnostics);
                String object = requiredText(
                        relation, "object", itemPath, artifactId, diagnostics);
                String type = requiredText(
                        relation, "relation_type", itemPath, artifactId, diagnostics);
                if (type != null && !"related".equals(type)) {
                    diagnostics.add(error("semantic_unsupported_relation_type",
                            itemPath + "/relation_type", artifactId,
                            "Unsupported thesaurus associative relation_type: " + type + ".",
                            "Use only related for associative relations; hierarchy and mappings "
                                    + "are separate typed contracts."));
                }
                if (subject != null && !concepts.containsKey(subject)) {
                    unknownReference(itemPath + "/subject", artifactId, subject, "concept", diagnostics);
                }
                if (object != null && !concepts.containsKey(object)) {
                    unknownReference(itemPath + "/object", artifactId, object, "concept", diagnostics);
                }
                if (subject != null && subject.equals(object)) {
                    diagnostics.add(error("semantic_duplicate_id", itemPath, artifactId,
                            "Associative relation cannot reference itself.",
                            "Use two distinct related concepts."));
                }
                if (subject != null && object != null) {
                    String key = subject + "|" + object;
                    if (!pairs.add(key)) {
                        diagnostics.add(error("semantic_duplicate_id", itemPath, artifactId,
                                "Duplicate associative relation.",
                                "Remove the duplicate related relation."));
                    }
                    reverseIndexes.put(key, index);
                }
            }
            for (Map.Entry<String, Integer> entry : reverseIndexes.entrySet()) {
                String[] endpoints = entry.getKey().split("\\|");
                if (!pairs.contains(endpoints[1] + "|" + endpoints[0])) {
                    diagnostics.add(error("semantic_asymmetric_association",
                            path + "/associative_relations/" + entry.getValue(), artifactId,
                            "Thesaurus related relation is not symmetric.",
                            "Declare the reverse related relation between the same concepts."));
                }
            }
        }
        JsonNode collections = requiredArray(root, "collections", path, artifactId, diagnostics);
        if (collections != null) {
            if (collections.isEmpty()) {
                diagnostics.add(requiredField(path + "/collections", artifactId,
                        "Thesaurus collections", "Declare at least one collection."));
            }
            Set<String> collectionIds = new HashSet<>();
            for (int index = 0; index < collections.size(); index++) {
                JsonNode collection = collections.get(index);
                String itemPath = path + "/collections/" + index;
                if (!requireObject(collection, itemPath, artifactId, diagnostics)) {
                    continue;
                }
                rejectUnknownFields(collection, Set.of("id", "label", "ordered", "members"),
                        itemPath, artifactId, diagnostics);
                String id = requiredText(collection, "id", itemPath, artifactId, diagnostics);
                requiredText(collection, "label", itemPath, artifactId, diagnostics);
                if (!collection.path("ordered").isBoolean()) {
                    diagnostics.add(requiredField(itemPath + "/ordered", artifactId,
                            "Collection ordered flag", "Set ordered to true or false."));
                }
                if (id != null && !collectionIds.add(id)) {
                    diagnostics.add(error("semantic_duplicate_id", itemPath + "/id", artifactId,
                            "Collection identity is declared more than once: " + id + ".",
                            "Use a unique collection identifier."));
                }
                JsonNode members = requiredArray(
                        collection, "members", itemPath, artifactId, diagnostics);
                if (members == null) {
                    continue;
                }
                if (members.isEmpty()) {
                    diagnostics.add(requiredField(itemPath + "/members", artifactId,
                            "Collection members", "Declare at least one member concept."));
                }
                Set<String> seenMembers = new HashSet<>();
                for (int memberIndex = 0; memberIndex < members.size(); memberIndex++) {
                    JsonNode member = members.get(memberIndex);
                    String memberPath = itemPath + "/members/" + memberIndex;
                    if (!member.isTextual() || member.asText().isBlank()) {
                        diagnostics.add(requiredField(memberPath, artifactId,
                                "Collection member", "Use a non-blank concept identifier."));
                        continue;
                    }
                    String memberId = member.asText();
                    if (!concepts.containsKey(memberId)) {
                        unknownReference(memberPath, artifactId, memberId, "concept", diagnostics);
                    }
                    if (!seenMembers.add(memberId)) {
                        diagnostics.add(error("semantic_duplicate_id", memberPath, artifactId,
                                "Collection member is repeated: " + memberId + ".",
                                "List each member concept at most once."));
                    }
                }
            }
        }
    }

    private void validateMappings(
            com.fasterxml.jackson.databind.node.ObjectNode root,
            String path,
            String artifactId,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        rejectUnknownFields(root, Set.of("contract_version", "mapping_set_id", "source_scheme",
                "target_scheme", "mappings"), path, artifactId, diagnostics);
        requiredText(root, "mapping_set_id", path, artifactId, diagnostics);
        requiredText(root, "source_scheme", path, artifactId, diagnostics);
        requiredText(root, "target_scheme", path, artifactId, diagnostics);
        JsonNode mappings = requiredArray(root, "mappings", path, artifactId, diagnostics);
        if (mappings == null) {
            return;
        }
        if (mappings.isEmpty()) {
            diagnostics.add(requiredField(path + "/mappings", artifactId,
                    "Mapping set", "Declare at least one typed mapping."));
        }
        Set<String> seen = new HashSet<>();
        for (int index = 0; index < mappings.size(); index++) {
            JsonNode mapping = mappings.get(index);
            String itemPath = path + "/mappings/" + index;
            if (!requireObject(mapping, itemPath, artifactId, diagnostics)) {
                continue;
            }
            rejectUnknownFields(mapping, Set.of("subject", "predicate", "object", "provenance"),
                    itemPath, artifactId, diagnostics);
            String subject = requiredText(mapping, "subject", itemPath, artifactId, diagnostics);
            String predicate = requiredText(
                    mapping, "predicate", itemPath, artifactId, diagnostics);
            String object = requiredText(mapping, "object", itemPath, artifactId, diagnostics);
            if (predicate != null && !MAPPING_PREDICATES.contains(predicate)) {
                diagnostics.add(error("semantic_unsupported_mapping_predicate",
                        itemPath + "/predicate", artifactId,
                        "Unsupported typed mapping predicate: " + predicate + ".",
                        "Use one of exact_match, close_match, broad_match, narrow_match, "
                                + "or related_match."));
            }
            if (subject != null && object != null && predicate != null
                    && !seen.add(subject + "|" + predicate + "|" + object)) {
                diagnostics.add(error("semantic_duplicate_id", itemPath, artifactId,
                        "Duplicate typed mapping assertion.",
                        "Remove the duplicate mapping assertion."));
            }
            JsonNode provenance = mapping.get("provenance");
            if (!requireObject(provenance, itemPath + "/provenance", artifactId, diagnostics)) {
                diagnostics.add(error("semantic_evidence_required",
                        itemPath + "/provenance", artifactId,
                        "Typed mapping requires provenance and evidence fields.",
                        "Provide agent, source_ref, evidence_ref, and method."));
                continue;
            }
            rejectUnknownFields(provenance, Set.of("agent", "source_ref", "evidence_ref", "method"),
                    itemPath + "/provenance", artifactId, diagnostics);
            for (String field : List.of("agent", "source_ref", "evidence_ref", "method")) {
                String value = requiredText(
                        provenance, field, itemPath + "/provenance", artifactId, diagnostics);
                if (value == null) {
                    diagnostics.add(error("semantic_evidence_required",
                            itemPath + "/provenance/" + field, artifactId,
                            "Typed mapping provenance is incomplete: missing " + field + ".",
                            "Provide non-blank " + field + " evidence for every mapping."));
                }
            }
        }
    }

    private void validateSchemaAssertions(
            com.fasterxml.jackson.databind.node.ObjectNode root,
            String path,
            String artifactId,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        rejectUnknownFields(root, Set.of("contract_version", "ontology_id", "assertions"),
                path, artifactId, diagnostics);
        requiredText(root, "ontology_id", path, artifactId, diagnostics);
        validateAssertions(root, path, artifactId, diagnostics, true);
    }

    private void validateInstanceEvidence(
            com.fasterxml.jackson.databind.node.ObjectNode root,
            String path,
            String artifactId,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        rejectUnknownFields(root, Set.of("contract_version", "graph_context_id", "assertions"),
                path, artifactId, diagnostics);
        requiredText(root, "graph_context_id", path, artifactId, diagnostics);
        validateAssertions(root, path, artifactId, diagnostics, false);
    }

    private void validateAssertions(
            com.fasterxml.jackson.databind.node.ObjectNode root,
            String path,
            String artifactId,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics,
            boolean schemaScope
    ) {
        JsonNode assertions = requiredArray(root, "assertions", path, artifactId, diagnostics);
        if (assertions == null) {
            return;
        }
        if (assertions.isEmpty()) {
            diagnostics.add(requiredField(path + "/assertions", artifactId,
                    schemaScope ? "Schema assertions" : "Instance/evidence assertions",
                    "Declare at least one assertion of the declared scope."));
        }
        Set<String> ids = new HashSet<>();
        for (int index = 0; index < assertions.size(); index++) {
            JsonNode assertion = assertions.get(index);
            String itemPath = path + "/assertions/" + index;
            if (!requireObject(assertion, itemPath, artifactId, diagnostics)) {
                continue;
            }
            Set<String> allowed = schemaScope
                    ? Set.of("id", "subject", "predicate", "object")
                    : Set.of("id", "subject", "predicate", "object", "evidence");
            rejectUnknownFields(assertion, allowed, itemPath, artifactId, diagnostics);
            String id = requiredText(assertion, "id", itemPath, artifactId, diagnostics);
            String subject = requiredText(assertion, "subject", itemPath, artifactId, diagnostics);
            String predicate = requiredText(
                    assertion, "predicate", itemPath, artifactId, diagnostics);
            String object = requiredText(assertion, "object", itemPath, artifactId, diagnostics);
            if (id != null && !ids.add(id)) {
                diagnostics.add(error("semantic_duplicate_id", itemPath + "/id", artifactId,
                        "Assertion identity is declared more than once: " + id + ".",
                        "Use a unique assertion identifier."));
            }
            if (predicate != null) {
                if (schemaScope && INSTANCE_PREDICATES.contains(predicate)) {
                    diagnostics.add(error("semantic_assertion_scope_violation",
                            itemPath + "/predicate", artifactId,
                            "Instance assertion predicate is not allowed in schema assertions.",
                            "Move instance statements to the instance-evidence contract."));
                } else if (!schemaScope && SCHEMA_PREDICATES.contains(predicate)) {
                    diagnostics.add(error("semantic_assertion_scope_violation",
                            itemPath + "/predicate", artifactId,
                            "Schema assertion predicate is not allowed in instance/evidence assertions.",
                            "Move schema statements to the schema-assertions contract."));
                } else if (schemaScope && !SCHEMA_PREDICATES.contains(predicate)) {
                    diagnostics.add(error("semantic_unsupported_assertion_predicate",
                            itemPath + "/predicate", artifactId,
                            "Unsupported schema assertion predicate: " + predicate + ".",
                            "Use subclass_of, domain, range, or datatype."));
                } else if (!schemaScope && !INSTANCE_PREDICATES.contains(predicate)) {
                    diagnostics.add(error("semantic_unsupported_assertion_predicate",
                            itemPath + "/predicate", artifactId,
                            "Unsupported instance assertion predicate: " + predicate + ".",
                            "Use instance_of, asserted_relation, or attribute_value."));
                }
            }
            if (schemaScope) {
                validateSchemaTarget(itemPath, artifactId, subject, predicate, object, diagnostics);
            } else {
                validateInstanceTarget(itemPath, artifactId, subject, predicate, object, diagnostics);
                validateEvidence(assertion, itemPath, artifactId, diagnostics);
            }
        }
    }

    private void validateSchemaTarget(
            String itemPath,
            String artifactId,
            String subject,
            String predicate,
            String object,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        if (predicate == null || subject == null || object == null
                || !SCHEMA_PREDICATES.contains(predicate)) {
            return;
        }
        boolean valid = switch (predicate) {
            case "subclass_of" -> subject.startsWith("class:") && object.startsWith("class:");
            case "domain" -> subject.startsWith("property:") && object.startsWith("class:");
            case "range" -> subject.startsWith("property:")
                    && (object.startsWith("class:") || object.startsWith("datatype:"));
            case "datatype" -> subject.startsWith("property:") && object.startsWith("datatype:");
            default -> false;
        };
        if (!valid) {
            diagnostics.add(error("semantic_assertion_scope_violation", itemPath, artifactId,
                    "Schema assertion uses incompatible subject/object identity kinds for "
                            + predicate + ".",
                    "Use class:/property:/datatype: schema identifiers appropriate to the predicate."));
        }
    }

    private void validateInstanceTarget(
            String itemPath,
            String artifactId,
            String subject,
            String predicate,
            String object,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        if (subject == null || predicate == null || object == null
                || !INSTANCE_PREDICATES.contains(predicate)) {
            return;
        }
        boolean valid = subject.startsWith("entity:")
                && switch (predicate) {
                    case "instance_of" -> object.startsWith("class:");
                    case "asserted_relation" -> object.startsWith("entity:");
                    case "attribute_value" -> true;
                    default -> false;
                };
        if (!valid) {
            diagnostics.add(error("semantic_assertion_scope_violation", itemPath, artifactId,
                    "Instance assertion must refer to concrete entity identity and a typed target "
                            + "for " + predicate + ".",
                    "Use entity: subject identity and class:/entity:/literal target as appropriate."));
        }
    }

    private void validateEvidence(
            JsonNode assertion,
            String itemPath,
            String artifactId,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        JsonNode evidence = assertion.get("evidence");
        if (!requireObject(evidence, itemPath + "/evidence", artifactId, diagnostics)) {
            diagnostics.add(error("semantic_evidence_required", itemPath + "/evidence", artifactId,
                    "Instance/evidence assertion requires an evidence object.",
                    "Provide source_ref, chunk_ref, and quote."));
            return;
        }
        rejectUnknownFields(evidence, Set.of("source_ref", "chunk_ref", "quote"),
                itemPath + "/evidence", artifactId, diagnostics);
        for (String field : List.of("source_ref", "chunk_ref", "quote")) {
            String value = requiredText(
                    evidence, field, itemPath + "/evidence", artifactId, diagnostics);
            if (value == null) {
                diagnostics.add(error("semantic_evidence_required",
                        itemPath + "/evidence/" + field, artifactId,
                        "Instance/evidence assertion is missing " + field + ".",
                        "Provide non-blank " + field + " evidence."));
            }
        }
    }

    private Map<String, Integer> concepts(
            com.fasterxml.jackson.databind.node.ObjectNode root,
            String path,
            String artifactId,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        Map<String, Integer> concepts = new HashMap<>();
        JsonNode array = requiredArray(root, "concepts", path, artifactId, diagnostics);
        if (array == null) {
            return concepts;
        }
        if (array.isEmpty()) {
            diagnostics.add(requiredField(path + "/concepts", artifactId, "Concepts",
                    "Declare at least one concept."));
        }
        for (int index = 0; index < array.size(); index++) {
            JsonNode concept = array.get(index);
            String itemPath = path + "/concepts/" + index;
            if (!requireObject(concept, itemPath, artifactId, diagnostics)) {
                continue;
            }
            rejectUnknownFields(concept, Set.of("id", "preferred_label"),
                    itemPath, artifactId, diagnostics);
            String id = requiredText(concept, "id", itemPath, artifactId, diagnostics);
            requiredText(concept, "preferred_label", itemPath, artifactId, diagnostics);
            if (id != null && concepts.putIfAbsent(id, index) != null) {
                diagnostics.add(error("semantic_duplicate_id", itemPath + "/id", artifactId,
                        "Concept identity is declared more than once: " + id + ".",
                        "Use a unique stable concept identifier."));
            }
        }
        return concepts;
    }

    private static JsonNode parse(
            byte[] content,
            String path,
            String artifactId,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        if (content == null || content.length == 0) {
            diagnostics.add(error("semantic_payload_malformed", path + "/content", artifactId,
                    "Semantic artifact payload is empty.",
                    "Provide valid JSON matching the declared contract profile."));
            return null;
        }
        try {
            return MAPPER.readTree(new String(content, StandardCharsets.UTF_8));
        } catch (Exception malformed) {
            diagnostics.add(error("semantic_payload_malformed", path + "/content", artifactId,
                    "Semantic artifact payload is not valid JSON.",
                    "Fix JSON syntax and validate against the declared contract profile."));
            return null;
        }
    }

    private Optional<ProfileContract> contract(String profileId) {
        if (profileId == null) {
            return Optional.empty();
        }
        return switch (profileId) {
            case TAXONOMY_PROFILE -> Optional.of(new ProfileContract(
                    ContractType.TAXONOMY, ProjectManifest.ArtifactKind.TAXONOMY));
            case THESAURUS_PROFILE -> Optional.of(new ProfileContract(
                    ContractType.THESAURUS, ProjectManifest.ArtifactKind.THESAURUS));
            case MAPPING_SET_PROFILE -> Optional.of(new ProfileContract(
                    ContractType.MAPPINGS, ProjectManifest.ArtifactKind.THESAURUS));
            case SCHEMA_ASSERTIONS_PROFILE -> Optional.of(new ProfileContract(
                    ContractType.SCHEMA_ASSERTIONS, ProjectManifest.ArtifactKind.ONTOLOGY_MODULE));
            case INSTANCE_EVIDENCE_PROFILE -> Optional.of(new ProfileContract(
                    ContractType.INSTANCE_EVIDENCE, ProjectManifest.ArtifactKind.GRAPH_CONTEXT));
            default -> Optional.empty();
        };
    }

    private static void reportCycles(
            Map<String, Set<String>> graph,
            String path,
            String artifactId,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        Set<String> visited = new HashSet<>();
        Set<String> visiting = new HashSet<>();
        for (String root : new TreeSet<>(graph.keySet())) {
            if (hasCycle(root, graph, visiting, visited)) {
                diagnostics.add(error("semantic_cycle_detected", path, artifactId,
                        "Taxonomy hierarchy contains a cycle.",
                        "Remove the cyclic hierarchy relation so the hierarchy is acyclic."));
                return;
            }
        }
    }

    private static boolean hasCycle(
            String node,
            Map<String, Set<String>> graph,
            Set<String> visiting,
            Set<String> visited
    ) {
        if (visiting.contains(node)) {
            return true;
        }
        if (!visited.add(node)) {
            return false;
        }
        visiting.add(node);
        for (String next : graph.getOrDefault(node, Set.of())) {
            if (hasCycle(next, graph, visiting, visited)) {
                return true;
            }
        }
        visiting.remove(node);
        return false;
    }

    private static String requiredText(
            JsonNode node,
            String field,
            String path,
            String artifactId,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            diagnostics.add(requiredField(path + "/" + field, artifactId,
                    "Semantic field " + field, "Provide a non-blank " + field + " value."));
            return null;
        }
        return value.asText();
    }

    private static JsonNode requiredArray(
            JsonNode node,
            String field,
            String path,
            String artifactId,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        JsonNode value = node.get(field);
        if (value == null || !value.isArray()) {
            diagnostics.add(requiredField(path + "/" + field, artifactId,
                    "Semantic field " + field, "Provide " + field + " as an array."));
            return null;
        }
        return value;
    }

    private static boolean requireObject(
            JsonNode node,
            String path,
            String artifactId,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        if (node == null || !node.isObject()) {
            diagnostics.add(requiredField(path, artifactId,
                    "Semantic object", "Provide a JSON object at this location."));
            return false;
        }
        return true;
    }

    private static void rejectUnknownFields(
            JsonNode node,
            Set<String> allowed,
            String path,
            String artifactId,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        var names = node.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (!allowed.contains(name)) {
                diagnostics.add(error("semantic_unsupported_field", path + "/" + name, artifactId,
                        "Unsupported semantic payload field: " + name + ".",
                        "Use only fields defined by the declared versioned contract profile."));
            }
        }
    }

    private static Diagnostic requiredField(
            String path, String artifactId, String field, String remediation) {
        return error("semantic_field_required", path, artifactId,
                field + " is required and must be non-blank/typed correctly.", remediation);
    }

    private static void unknownReference(
            String path,
            String artifactId,
            String reference,
            String expected,
            List<ProjectManifestValidationResult.Diagnostic> diagnostics
    ) {
        diagnostics.add(error("semantic_unknown_reference", path, artifactId,
                "Reference does not resolve to a declared " + expected + ": " + reference + ".",
                "Declare the referenced " + expected + " identity or correct the reference."));
    }

    private static Diagnostic error(
            String code,
            String path,
            String artifactId,
            String message,
            String remediation
    ) {
        return ProjectManifestValidationResult.Diagnostic.error(
                code, path, artifactId, message, remediation);
    }

    private static List<ProjectManifestValidationResult.Diagnostic> sorted(
            List<ProjectManifestValidationResult.Diagnostic> diagnostics) {
        return diagnostics.stream()
                .sorted(Comparator.comparing(ProjectManifestValidationResult.Diagnostic::path)
                        .thenComparing(ProjectManifestValidationResult.Diagnostic::code)
                        .thenComparing(ProjectManifestValidationResult.Diagnostic::message)
                        .thenComparing(ProjectManifestValidationResult.Diagnostic::remediation))
                .toList();
    }

    private enum ContractType {
        TAXONOMY,
        THESAURUS,
        MAPPINGS,
        SCHEMA_ASSERTIONS,
        INSTANCE_EVIDENCE
    }

    private record ProfileContract(ContractType type, ProjectManifest.ArtifactKind expectedKind) {
    }
}
