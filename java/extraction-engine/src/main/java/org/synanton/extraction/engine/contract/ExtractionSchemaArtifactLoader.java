package org.synanton.extraction.engine.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Verifies and loads a compiled extraction schema artifact at the #827/#824 adapter seam.
 *
 * <p>Missing or mismatched digests fail closed before prompt/line-schema use; unknown schema or
 * line-schema versions are refused. No legacy/unversioned vocabulary fallback is attempted.</p>
 */
public final class ExtractionSchemaArtifactLoader {
    public static final String SCHEMA_ID = "synanton.extraction.schema";
    public static final String SUPPORTED_SCHEMA_FORMAT_VERSION = "1.0.0";
    public static final String SUPPORTED_JSONL_CONTRACT_VERSION = "synanton.extraction.jsonl/v1";

    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Set<String> PROPERTY_KINDS = Set.of("object", "datatype");

    private static final ObjectMapper CANONICAL_MAPPER = new ObjectMapper();

    private final ObjectMapper mapper = new ObjectMapper();

    public ExtractionSchemaArtifact load(Path path) throws IOException {
        return load(mapper.readTree(Files.readString(path, StandardCharsets.UTF_8)));
    }

    public ExtractionSchemaArtifact load(JsonNode root) {
        if (root == null || !root.isObject()) {
            throw invalid("artifact must be a JSON object", null);
        }
        requireText(root, "schema_id", "schema_id");
        if (!SCHEMA_ID.equals(root.path("schema_id").asText())) {
            throw invalid("unsupported schema_id: " + root.path("schema_id").asText(), "schema_id");
        }
        String schemaFormat = requireText(root, "schema_format_version", "schema_format_version");
        if (!SUPPORTED_SCHEMA_FORMAT_VERSION.equals(schemaFormat)) {
            throw invalid("unsupported schema format version: " + schemaFormat,
                "schema_format_version");
        }
        String compilerVersion = requireText(root, "compiler_version", "compiler_version");

        JsonNode release = requireObject(root.get("ontology_release"), "ontology_release");
        String ontologyId = requireText(release, "ontology_id", "ontology_release.ontology_id");
        String releaseId = requireText(release, "release_id", "ontology_release.release_id");
        String releaseDigest = requireDigest(release, "release_digest",
            "ontology_release.release_digest");
        String irDigest = requireDigest(release, "ir_digest", "ontology_release.ir_digest");

        JsonNode declaredDigestNode = root.get("schema_digest");
        if (declaredDigestNode == null || declaredDigestNode.isNull()
            || declaredDigestNode.asText().isBlank()) {
            throw new SchemaArtifactException("SCHEMA_DIGEST_REQUIRED",
                "artifact is missing schema_digest", "schema_digest");
        }
        String declaredDigest = declaredDigestNode.asText();
        if (!SHA256.matcher(declaredDigest).matches()) {
            throw invalid("schema_digest must be 64 lowercase hexadecimal characters",
                "schema_digest");
        }
        ObjectNode payload = ((ObjectNode) root).deepCopy();
        payload.remove("schema_digest");
        String computedDigest = canonicalSha256(payload);
        if (!computedDigest.equals(declaredDigest)) {
            throw new SchemaArtifactException("SCHEMA_DIGEST_MISMATCH",
                "artifact schema_digest does not match canonical artifact bytes", "schema_digest");
        }

        Map<String, LoadedClass> classes = classes(root.get("classes"));
        Map<String, ExtractionSchemaArtifact.PropertyDefinition> properties =
            properties(root.get("properties"), classes);
        JsonNode lineSchema = lineSchema(root.get("line_schema"));
        return new ExtractionSchemaArtifact(
            schemaFormat, compilerVersion, ontologyId, releaseId, releaseDigest,
            irDigest, declaredDigest, Set.copyOf(classes.keySet()), properties, lineSchema);
    }

    public static String canonicalSha256(JsonNode node) {
        try {
            byte[] bytes = CANONICAL_MAPPER.writeValueAsBytes(sort(node));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        } catch (IOException error) {
            throw new IllegalStateException("Could not canonicalize schema artifact", error);
        }
    }

    private record LoadedClass(String id, List<String> parents) {}

    private Map<String, LoadedClass> classes(JsonNode node) {
        if (node == null || !node.isArray()) {
            throw invalid("classes must be an array", "classes");
        }
        Map<String, LoadedClass> result = new TreeMap<>();
        int index = 0;
        for (JsonNode item : node) {
            String path = "classes[" + index + "]";
            if (!item.isObject()) {
                throw invalid("class must be an object", path);
            }
            String id = requireText(item, "id", path + ".id");
            if (result.put(id, new LoadedClass(id, strings(item.get("parents"), path + ".parents"))) != null) {
                throw invalid("duplicate class id: " + id, path + ".id");
            }
            index++;
        }
        if (result.isEmpty()) {
            throw invalid("classes must not be empty", "classes");
        }
        return result;
    }

    private Map<String, ExtractionSchemaArtifact.PropertyDefinition> properties(
        JsonNode node, Map<String, LoadedClass> classes
    ) {
        if (node == null || !node.isArray()) {
            throw invalid("properties must be an array", "properties");
        }
        Map<String, ExtractionSchemaArtifact.PropertyDefinition> parsed = new TreeMap<>();
        int index = 0;
        for (JsonNode item : node) {
            String path = "properties[" + index + "]";
            if (!item.isObject()) {
                throw invalid("property must be an object", path);
            }
            String id = requireText(item, "id", path + ".id");
            String kind = requireText(item, "kind", path + ".kind");
            if (!PROPERTY_KINDS.contains(kind)) {
                throw invalid("unsupported property kind: " + kind, path + ".kind");
            }
            List<String> domain = strings(item.get("domain"), path + ".domain");
            if (domain.isEmpty()) {
                throw invalid("property domain must not be empty", path + ".domain");
            }
            for (String type : domain) {
                if (!classes.containsKey(type)) {
                    throw invalid("property domain references unknown class: " + type,
                        path + ".domain");
                }
            }
            String range = requireText(item, "range", path + ".range");
            if ("object".equals(kind) && !classes.containsKey(range)) {
                throw invalid("object property range references unknown class: " + range,
                    path + ".range");
            }
            String inverse = nullableText(item.get("inverse_of"), path + ".inverse_of");
            var definition = new ExtractionSchemaArtifact.PropertyDefinition(
                id, kind, domain, range, inverse);
            if (parsed.put(id, definition) != null) {
                throw invalid("duplicate property id: " + id, path + ".id");
            }
            index++;
        }
        for (var entry : parsed.entrySet()) {
            if (entry.getValue().inverseOf() != null) {
                var inverse = parsed.get(entry.getValue().inverseOf());
                if (inverse == null || !"object".equals(inverse.kind())) {
                    throw invalid("unknown inverse property: " + entry.getValue().inverseOf(),
                        "properties." + entry.getKey() + ".inverse_of");
                }
            }
        }
        return Map.copyOf(parsed);
    }

    private JsonNode lineSchema(JsonNode node) {
        if (node == null || !node.isObject()) {
            throw invalid("line_schema must be an object", "line_schema");
        }
        String version = requireText(node, "jsonl_contract_version",
            "line_schema.jsonl_contract_version");
        if (!SUPPORTED_JSONL_CONTRACT_VERSION.equals(version)) {
            throw new SchemaArtifactException("LINE_SCHEMA_UNSUPPORTED",
                "unsupported JSONL line-schema contract version: " + version,
                "line_schema.jsonl_contract_version");
        }
        JsonNode jsonSchema = requireObject(node.get("json_schema"), "line_schema.json_schema");
        if (!jsonSchema.path("oneOf").isArray() || !jsonSchema.path("$defs").isObject()) {
            throw invalid("line_schema must define oneOf and $defs", "line_schema.json_schema");
        }
        return node.deepCopy();
    }

    private static JsonNode sort(JsonNode node) {
        if (node.isObject()) {
            ObjectNode sorted = CANONICAL_MAPPER.createObjectNode();
            List<String> names = new ArrayList<>();
            node.fieldNames().forEachRemaining(names::add);
            names.sort(String::compareTo);
            for (String name : names) {
                sorted.set(name, sort(node.get(name)));
            }
            return sorted;
        }
        if (node.isArray()) {
            ArrayNode sorted = CANONICAL_MAPPER.createArrayNode();
            node.forEach(item -> sorted.add(sort(item)));
            return sorted;
        }
        return node;
    }

    private String requireText(JsonNode object, String field, String path) {
        JsonNode value = object.get(field);
        if (value == null || value.isNull() || !value.isTextual() || value.asText().isBlank()) {
            throw invalid("missing or blank " + path, path);
        }
        return value.asText();
    }

    private String requireDigest(JsonNode object, String field, String path) {
        String value = requireText(object, field, path);
        if (!SHA256.matcher(value).matches()) {
            throw invalid(path + " must be 64 lowercase hexadecimal characters", path);
        }
        return value;
    }

    private JsonNode requireObject(JsonNode node, String path) {
        if (node == null || !node.isObject()) {
            throw invalid("expected JSON object", path);
        }
        return node;
    }

    private String nullableText(JsonNode node, String path) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw invalid("expected string or null", path);
        }
        return node.asText().isBlank() ? null : node.asText();
    }

    private List<String> strings(JsonNode node, String path) {
        if (node == null || !node.isArray()) {
            throw invalid("expected JSON array", path);
        }
        List<String> values = new ArrayList<>();
        int index = 0;
        for (JsonNode item : node) {
            if (!item.isTextual() || item.asText().isBlank()) {
                throw invalid("expected non-blank string", path + "[" + index + "]");
            }
            values.add(item.asText());
            index++;
        }
        return values;
    }

    private SchemaArtifactException invalid(String message, String field) {
        return new SchemaArtifactException("SCHEMA_ARTIFACT_INVALID", message, field);
    }
}
