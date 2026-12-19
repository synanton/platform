package org.synanton.extraction.compiler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Deterministic, LLM-free OGCE schema compiler implementing the #827 contract.
 *
 * <p>Input is a pinned immutable release identity plus stored ontology IR. Output is a canonical
 * extraction schema artifact containing classes, properties, domain/range, an embedded JSONL line
 * schema, and a content digest. Unsupported or malformed input fails closed with a structured
 * {@link SchemaCompileException}.</p>
 */
public final class SchemaCompiler {
    public static final String SCHEMA_ID = "synanton.extraction.schema";
    public static final String SUPPORTED_SCHEMA_FORMAT_VERSION = "1.0.0";
    public static final String SUPPORTED_COMPILER_VERSION = "ogce-schema-compiler-0.1.0";
    public static final String JSONL_CONTRACT_VERSION = "synanton.extraction.jsonl/v1";
    public static final String JSON_SCHEMA_DIALECT = "https://json-schema.org/draft/2020-12/schema";
    public static final String SCHEMA_FILENAME = "extraction-schema.json";

    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Set<String> SUPPORTED_DATATYPES = Set.of(
        "xsd:string", "xsd:integer", "xsd:int", "xsd:long", "xsd:short", "xsd:byte",
        "xsd:boolean", "xsd:decimal", "xsd:double", "xsd:float", "xsd:date", "xsd:dateTime",
        "xsd:time", "xsd:anyURI", "xsd:nonNegativeInteger", "xsd:positiveInteger");
    private static final Set<String> TOP_LEVEL_KEYS = Set.of("ontology", "classes", "relations");
    private static final Set<String> ONTOLOGY_KEYS = Set.of(
        "id", "namespace", "prefix", "label", "description");
    private static final Set<String> CLASS_KEYS = Set.of(
        "id", "label", "description", "aliases", "superTypes", "parents", "properties");
    private static final Set<String> CLASS_PROPERTY_KEYS = Set.of(
        "id", "name", "label", "description", "aliases", "domain", "datatype", "range");
    private static final Set<String> RELATION_KEYS = Set.of(
        "id", "label", "description", "aliases", "domain", "range", "inverseOf", "inverse_of");

    /**
     * Trusted read-only release lookup used by the compiler. Production wiring must be backed by
     * the immutable release-by-ID repository API (for example
     * {@code SyntologyReleaseClient::resolveRelease}), never by an alias or caller-authored
     * identity that merely agrees with the request.
     */
    @FunctionalInterface
    public interface ReleaseResolver {
        ReleaseIdentity resolveRelease(String releaseId);
    }

    public record CompileResult(JsonNode artifact, String schemaDigest) {
        public void writeTo(Path outputDir) {
            try {
                Files.createDirectories(outputDir);
                Path target = outputDir.resolve(SCHEMA_FILENAME);
                Path temp = Files.createTempFile(outputDir, SCHEMA_FILENAME + ".", ".tmp");
                try {
                    Files.writeString(temp, CanonicalJson.pretty(artifact), StandardCharsets.UTF_8);
                    try {
                        Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                    } catch (AtomicMoveNotSupportedException unsupported) {
                        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                } finally {
                    Files.deleteIfExists(temp);
                }
            } catch (IOException error) {
                throw new IllegalStateException(
                    "Could not write extraction schema artifact to " + outputDir, error);
            }
        }

        public String canonicalJson() {
            return CanonicalJson.pretty(artifact);
        }
    }

    private record PropertyDefinition(
        String id,
        String label,
        String description,
        List<String> aliases,
        String kind,
        List<String> domain,
        String range,
        String inverseOf,
        String sourcePath
    ) {}

    private record ClassDefinition(
        String id,
        String label,
        String description,
        List<String> aliases,
        List<String> parents,
        List<PropertyDefinition> properties,
        String sourcePath
    ) {}

    private record RelationDefinition(
        String id,
        String label,
        String description,
        List<String> aliases,
        List<String> domain,
        String range,
        String inverseOf,
        String sourcePath
    ) {}

    public CompileResult compile(SchemaCompileRequest request, ReleaseResolver releaseResolver) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(releaseResolver, "releaseResolver");
        validateRequest(request);
        ReleaseIdentity resolvedRelease = releaseResolver.resolveRelease(request.releaseId());
        if (resolvedRelease == null) {
            throw new SchemaCompileException(
                "ONTOLOGY_RELEASE_NOT_FOUND",
                "pinned release could not be resolved by release id",
                "ontology_release.release_id", null, request.releaseId());
        }
        verifyResolvedRelease(request, resolvedRelease);
        JsonNode ir = request.ontologyIr();
        if (!ir.isObject()) {
            throw error("ONTOLOGY_IR_MALFORMED", "ontology_ir must be a JSON object", "ontologyIr");
        }
        rejectUnknownFields(ir, TOP_LEVEL_KEYS, "ontology_ir");
        JsonNode ontology = requireObject(ir.get("ontology"), "ontology_ir.ontology");
        rejectUnknownFields(ontology, ONTOLOGY_KEYS, "ontology_ir.ontology");
        String ontologyId = requireText(ontology.get("id"), "ontology_ir.ontology.id").strip();
        if (!ontologyId.equals(request.ontologyId())) {
            throw new SchemaCompileException(
                "ONTOLOGY_ID_MISMATCH",
                "IR ontology id does not match pinned release ontology id",
                "ontology_ir.ontology.id", request.ontologyId(), ontologyId);
        }
        String computedIrDigest = CanonicalJson.sha256(ir);
        if (!computedIrDigest.equals(request.irDigest())) {
            throw new SchemaCompileException(
                "ONTOLOGY_IR_DIGEST_MISMATCH",
                "ontology_ir canonical digest does not match ir_digest",
                "ir_digest", request.irDigest(), computedIrDigest);
        }

        Map<String, ClassDefinition> classes = classes(ir.get("classes"));
        List<RelationDefinition> relations = relations(ir.get("relations"));
        validateClassHierarchy(classes);
        List<PropertyDefinition> properties = properties(classes, relations);
        ObjectNode artifact = artifact(request, classes, properties);
        String schemaDigest = digestArtifact(artifact);
        artifact.put("schema_digest", schemaDigest);
        return new CompileResult(artifact, schemaDigest);
    }

    private void verifyResolvedRelease(SchemaCompileRequest request,
                                       ReleaseIdentity resolvedRelease) {
        if (!request.ontologyId().equals(resolvedRelease.ontologyId())) {
            throw new SchemaCompileException(
                "ONTOLOGY_RELEASE_DIGEST_MISMATCH",
                "resolved release ontology id does not match pinned request",
                "ontology_release.ontology_id", resolvedRelease.ontologyId(),
                request.ontologyId());
        }
        if (!request.releaseId().equals(resolvedRelease.releaseId())) {
            throw new SchemaCompileException(
                "ONTOLOGY_RELEASE_DIGEST_MISMATCH",
                "resolved release id does not match pinned request",
                "ontology_release.release_id", resolvedRelease.releaseId(),
                request.releaseId());
        }
        if (!request.releaseDigest().equals(resolvedRelease.releaseDigest())) {
            throw new SchemaCompileException(
                "ONTOLOGY_RELEASE_DIGEST_MISMATCH",
                "resolved release digest does not match pinned request",
                "ontology_release.release_digest", resolvedRelease.releaseDigest(),
                request.releaseDigest());
        }
    }

    private void validateRequest(SchemaCompileRequest request) {
        String format = requireRequestField(request.schemaFormatVersion(), "schema_format_version");
        if (!SUPPORTED_SCHEMA_FORMAT_VERSION.equals(format)) {
            throw new SchemaCompileException(
                "SCHEMA_FORMAT_UNSUPPORTED",
                "unsupported schema format version", "schema_format_version",
                SUPPORTED_SCHEMA_FORMAT_VERSION, format);
        }
        String compiler = requireRequestField(request.compilerVersion(), "compiler_version");
        if (!SUPPORTED_COMPILER_VERSION.equals(compiler)) {
            throw new SchemaCompileException(
                "COMPILER_VERSION_UNSUPPORTED",
                "unsupported compiler version", "compiler_version",
                SUPPORTED_COMPILER_VERSION, compiler);
        }
        requireRequestField(request.ontologyId(), "ontology_id");
        requireRequestField(request.releaseId(), "release_id");
        requireDigest(request.releaseDigest(), "release_digest");
        requireDigest(request.irDigest(), "ir_digest");
    }

    private Map<String, ClassDefinition> classes(JsonNode classesNode) {
        ArrayNode array = requireArray(classesNode, "ontology_ir.classes");
        if (array.isEmpty()) {
            throw error("ONTOLOGY_IR_MALFORMED", "ontology_ir.classes must not be empty",
                "ontology_ir.classes");
        }
        Map<String, ClassDefinition> classes = new TreeMap<>();
        int index = 0;
        for (JsonNode node : array) {
            String path = "ontology_ir.classes[" + index + "]";
            ObjectNode object = requireObject(node, path);
            rejectUnknownFields(object, CLASS_KEYS, path);
            String id = requireText(object.get("id"), path + ".id").strip();
            if (id.isEmpty()) {
                throw error("ONTOLOGY_IR_MALFORMED", "class id must not be blank", path + ".id");
            }
            if (classes.containsKey(id)) {
                throw error("ONTOLOGY_DUPLICATE_ID", "duplicate class id: " + id, path + ".id");
            }
            String label = label(object.get("label"), id, path + ".label");
            String description = description(object.get("description"), path + ".description");
            List<String> aliases = aliases(object.get("aliases"), path + ".aliases");
            TreeSet<String> parents = new TreeSet<>();
            readStringArray(object.get("superTypes"), path + ".superTypes", parents, true);
            readStringArray(object.get("parents"), path + ".parents", parents, true);
            List<PropertyDefinition> properties = classProperties(
                object.get("properties"), id, path + ".properties");
            classes.put(id, new ClassDefinition(
                id, label, description, aliases, List.copyOf(parents), properties, path));
            index++;
        }
        return classes;
    }

    private List<PropertyDefinition> classProperties(JsonNode node, String ownerClass, String path) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        ArrayNode array = requireArray(node, path);
        List<PropertyDefinition> result = new ArrayList<>();
        int index = 0;
        for (JsonNode item : array) {
            String itemPath = path + "[" + index + "]";
            ObjectNode object = requireObject(item, itemPath);
            rejectUnknownFields(object, CLASS_PROPERTY_KEYS, itemPath);
            String id = classPropertyId(object, itemPath);
            String label = label(object.get("label"), id, itemPath + ".label");
            String description = description(object.get("description"), itemPath + ".description");
            List<String> aliases = aliases(object.get("aliases"), itemPath + ".aliases");
            TreeSet<String> domain = new TreeSet<>();
            if (object.has("domain")) {
                readDomain(object.get("domain"), itemPath + ".domain", domain);
            } else {
                domain.add(ownerClass);
            }
            String datatype = textOrNull(object.get("datatype"), itemPath + ".datatype");
            String range = textOrNull(object.get("range"), itemPath + ".range");
            if (datatype != null && range != null && !datatype.equals(range)) {
                throw error("ONTOLOGY_IR_MALFORMED",
                    "class property has conflicting datatype and range", itemPath);
            }
            if (datatype != null && !SUPPORTED_DATATYPES.contains(datatype)) {
                throw error("ONTOLOGY_DATATYPE_UNSUPPORTED",
                    "unsupported datatype: " + datatype, itemPath + ".datatype");
            }
            String propertyRange = datatype != null ? datatype : range;
            if (propertyRange == null || propertyRange.isBlank()) {
                throw error("ONTOLOGY_DATATYPE_UNSUPPORTED",
                    "class property requires a datatype/range", itemPath);
            }
            String kind = SUPPORTED_DATATYPES.contains(propertyRange) ? "datatype" : "object";
            result.add(new PropertyDefinition(
                id, label, description, aliases, kind, List.copyOf(domain),
                propertyRange, null, itemPath));
            index++;
        }
        return result;
    }

    private String classPropertyId(ObjectNode object, String path) {
        String id = textOrNull(object.get("id"), path + ".id");
        String name = textOrNull(object.get("name"), path + ".name");
        if (id == null && name == null) {
            throw error("ONTOLOGY_IR_MALFORMED", "class property requires id or name", path);
        }
        if (id != null && name != null && !id.strip().equals(name.strip())) {
            throw error("ONTOLOGY_IR_MALFORMED",
                "class property id and name disagree", path);
        }
        String value = (id != null ? id : name).strip();
        if (value.isEmpty()) {
            throw error("ONTOLOGY_IR_MALFORMED", "class property id must not be blank", path);
        }
        return value;
    }

    private List<RelationDefinition> relations(JsonNode relationsNode) {
        ArrayNode array = requireArray(relationsNode, "ontology_ir.relations");
        List<RelationDefinition> result = new ArrayList<>();
        int index = 0;
        for (JsonNode node : array) {
            String path = "ontology_ir.relations[" + index + "]";
            ObjectNode object = requireObject(node, path);
            rejectUnknownFields(object, RELATION_KEYS, path);
            String id = requireText(object.get("id"), path + ".id").strip();
            if (id.isEmpty()) {
                throw error("ONTOLOGY_IR_MALFORMED", "relation id must not be blank", path + ".id");
            }
            String label = label(object.get("label"), id, path + ".label");
            String description = description(object.get("description"), path + ".description");
            List<String> aliases = aliases(object.get("aliases"), path + ".aliases");
            TreeSet<String> domain = new TreeSet<>();
            readDomain(object.get("domain"), path + ".domain", domain);
            if (domain.isEmpty()) {
                throw error("ONTOLOGY_IR_MALFORMED", "relation domain must not be empty",
                    path + ".domain");
            }
            String range = requireText(object.get("range"), path + ".range").strip();
            String inverseOf = textOrNull(object.get("inverseOf"), path + ".inverseOf");
            if (inverseOf == null) {
                inverseOf = textOrNull(object.get("inverse_of"), path + ".inverse_of");
            }
            if (inverseOf != null && inverseOf.isBlank()) {
                inverseOf = null;
            }
            result.add(new RelationDefinition(
                id, label, description, aliases, List.copyOf(domain), range,
                inverseOf == null ? null : inverseOf.strip(), path));
            index++;
        }
        return result;
    }

    private void validateClassHierarchy(Map<String, ClassDefinition> classes) {
        for (ClassDefinition definition : classes.values()) {
            for (String parent : definition.parents()) {
                if (!classes.containsKey(parent)) {
                    throw error("ONTOLOGY_UNKNOWN_REFERENCE",
                        "unknown superclass: " + parent, definition.sourcePath() + ".parents");
                }
            }
        }
        Map<String, Integer> state = new LinkedHashMap<>();
        for (String id : classes.keySet()) {
            visitClass(id, classes, state, new LinkedHashSet<>());
        }
    }

    private void visitClass(String id, Map<String, ClassDefinition> classes,
                            Map<String, Integer> state, Set<String> stack) {
        Integer current = state.get(id);
        if (current != null && current == 1) {
            throw error("ONTOLOGY_SUBCLASS_CYCLE",
                "class inheritance cycle involving " + id, classes.get(id).sourcePath());
        }
        if (current != null && current == 2) {
            return;
        }
        state.put(id, 1);
        stack.add(id);
        ClassDefinition definition = classes.get(id);
        for (String parent : definition.parents()) {
            visitClass(parent, classes, state, stack);
        }
        stack.remove(id);
        state.put(id, 2);
    }

    private List<PropertyDefinition> properties(Map<String, ClassDefinition> classes,
                                                List<RelationDefinition> relations) {
        Map<String, PropertyDefinition> byId = new TreeMap<>();
        for (ClassDefinition classDef : classes.values()) {
            for (PropertyDefinition property : classDef.properties()) {
                putProperty(byId, property);
            }
        }
        for (RelationDefinition relation : relations) {
            PropertyDefinition property = new PropertyDefinition(
                relation.id(), relation.label(), relation.description(), relation.aliases(),
                "object", relation.domain(), relation.range(), relation.inverseOf(),
                relation.sourcePath());
            putProperty(byId, property);
        }
        for (PropertyDefinition property : byId.values()) {
            validateProperty(property, classes, byId);
        }
        return List.copyOf(byId.values());
    }

    private void putProperty(Map<String, PropertyDefinition> byId, PropertyDefinition property) {
        if (byId.put(property.id(), property) != null) {
            throw error("ONTOLOGY_DUPLICATE_ID",
                "duplicate property id: " + property.id(), property.sourcePath());
        }
    }

    private void validateProperty(PropertyDefinition property,
                                  Map<String, ClassDefinition> classes,
                                  Map<String, PropertyDefinition> allProperties) {
        if (property.domain().isEmpty()) {
            throw error("ONTOLOGY_IR_MALFORMED", "property domain must not be empty",
                property.sourcePath() + ".domain");
        }
        for (String type : property.domain()) {
            if (!classes.containsKey(type)) {
                throw error("ONTOLOGY_UNKNOWN_REFERENCE",
                    "unknown property domain class: " + type, property.sourcePath() + ".domain");
            }
        }
        if ("object".equals(property.kind())) {
            if (!classes.containsKey(property.range())) {
                throw error("ONTOLOGY_UNKNOWN_REFERENCE",
                    "unknown property range class: " + property.range(),
                    property.sourcePath() + ".range");
            }
        } else if (!SUPPORTED_DATATYPES.contains(property.range())) {
            throw error("ONTOLOGY_DATATYPE_UNSUPPORTED",
                "unsupported datatype: " + property.range(), property.sourcePath() + ".range");
        }
        if (property.inverseOf() != null) {
            PropertyDefinition inverse = allProperties.get(property.inverseOf());
            if (inverse == null || !"object".equals(inverse.kind())) {
                throw error("ONTOLOGY_UNKNOWN_REFERENCE",
                    "unknown inverse property: " + property.inverseOf(),
                    property.sourcePath() + ".inverseOf");
            }
        }
    }

    private ObjectNode artifact(SchemaCompileRequest request,
                                Map<String, ClassDefinition> classes,
                                List<PropertyDefinition> properties) {
        ObjectNode artifact = CanonicalJson.object();
        artifact.put("schema_id", SCHEMA_ID);
        artifact.put("schema_format_version", request.schemaFormatVersion());
        artifact.put("compiler_version", request.compilerVersion());
        ObjectNode release = CanonicalJson.object();
        release.put("ontology_id", request.ontologyId());
        release.put("release_id", request.releaseId());
        release.put("release_digest", request.releaseDigest());
        release.put("ir_digest", request.irDigest());
        artifact.set("ontology_release", release);

        ArrayNode classesNode = CanonicalJson.array();
        for (ClassDefinition definition : classes.values()) {
            ObjectNode item = CanonicalJson.object();
            item.put("id", definition.id());
            item.put("label", definition.label());
            if (definition.description() == null) {
                item.putNull("description");
            } else {
                item.put("description", definition.description());
            }
            item.set("aliases", CanonicalJson.mapper().valueToTree(definition.aliases()));
            item.set("parents", CanonicalJson.mapper().valueToTree(definition.parents()));
            classesNode.add(item);
        }
        artifact.set("classes", classesNode);

        ArrayNode propertiesNode = CanonicalJson.array();
        for (PropertyDefinition property : properties) {
            ObjectNode item = CanonicalJson.object();
            item.put("id", property.id());
            item.put("label", property.label());
            if (property.description() == null) {
                item.putNull("description");
            } else {
                item.put("description", property.description());
            }
            item.set("aliases", CanonicalJson.mapper().valueToTree(property.aliases()));
            item.put("kind", property.kind());
            item.set("domain", CanonicalJson.mapper().valueToTree(property.domain()));
            item.put("range", property.range());
            if (property.inverseOf() == null) {
                item.putNull("inverse_of");
            } else {
                item.put("inverse_of", property.inverseOf());
            }
            propertiesNode.add(item);
        }
        artifact.set("properties", propertiesNode);
        artifact.set("line_schema", lineSchema(classes, properties));
        return artifact;
    }

    private ObjectNode lineSchema(Map<String, ClassDefinition> classes,
                                  List<PropertyDefinition> properties) {
        ArrayNode entityTypes = CanonicalJson.array();
        for (String id : classes.keySet()) {
            entityTypes.add(id);
        }
        ArrayNode predicates = CanonicalJson.array();
        for (PropertyDefinition property : properties) {
            if ("object".equals(property.kind())) {
                predicates.add(property.id());
            }
        }
        ObjectNode lineSchema = CanonicalJson.object();
        lineSchema.put("jsonl_contract_version", JSONL_CONTRACT_VERSION);
        ObjectNode jsonSchema = CanonicalJson.object();
        jsonSchema.put("$schema", JSON_SCHEMA_DIALECT);
        jsonSchema.put("type", "object");
        ArrayNode oneOf = CanonicalJson.array();
        oneOf.add(ref("#/$defs/entityLine"));
        oneOf.add(ref("#/$defs/relationLine"));
        jsonSchema.set("oneOf", oneOf);
        ObjectNode defs = CanonicalJson.object();

        ObjectNode entityLine = CanonicalJson.object();
        entityLine.put("type", "object");
        entityLine.set("required", strings("type", "surfaceForm", "proposedType"));
        ObjectNode entityProperties = CanonicalJson.object();
        entityProperties.set("type", constString("entity"));
        entityProperties.set("surfaceForm", minLengthString(1));
        entityProperties.set("proposedType", stringEnum(entityTypes));
        entityProperties.set("charStart", nonNegativeInteger());
        entityProperties.set("charEnd", nonNegativeInteger());
        entityLine.set("properties", entityProperties);
        defs.set("entityLine", entityLine);

        ObjectNode relationLine = CanonicalJson.object();
        relationLine.put("type", "object");
        relationLine.set("required", strings(
            "type", "subjectForm", "predicate", "objectForm", "evidenceQuote"));
        ObjectNode relationProperties = CanonicalJson.object();
        relationProperties.set("type", constString("relation"));
        relationProperties.set("subjectForm", minLengthString(1));
        relationProperties.set("predicate", stringEnum(predicates));
        relationProperties.set("objectForm", minLengthString(1));
        relationProperties.set("evidenceQuote", minLengthString(1));
        relationLine.set("properties", relationProperties);
        defs.set("relationLine", relationLine);
        jsonSchema.set("$defs", defs);
        lineSchema.set("json_schema", jsonSchema);
        return lineSchema;
    }

    private ObjectNode ref(String value) {
        ObjectNode node = CanonicalJson.object();
        node.put("$ref", value);
        return node;
    }

    private ObjectNode constString(String value) {
        ObjectNode node = CanonicalJson.object();
        node.put("const", value);
        return node;
    }

    private ObjectNode minLengthString(int minLength) {
        ObjectNode node = CanonicalJson.object();
        node.put("type", "string");
        node.put("minLength", minLength);
        return node;
    }

    private ObjectNode nonNegativeInteger() {
        ObjectNode node = CanonicalJson.object();
        node.put("type", "integer");
        node.put("minimum", 0);
        return node;
    }

    private ObjectNode stringEnum(ArrayNode values) {
        ObjectNode node = CanonicalJson.object();
        node.put("type", "string");
        node.set("enum", values);
        return node;
    }

    private ArrayNode strings(String... values) {
        ArrayNode array = CanonicalJson.array();
        for (String value : values) {
            array.add(value);
        }
        return array;
    }

    private String digestArtifact(JsonNode artifact) {
        ObjectNode payload = ((ObjectNode) artifact).deepCopy();
        payload.remove("schema_digest");
        return CanonicalJson.sha256(payload);
    }

    private static void rejectUnknownFields(JsonNode object, Set<String> allowed, String path) {
        if (!object.isObject()) {
            throw error("ONTOLOGY_IR_MALFORMED", "expected JSON object", path);
        }
        List<String> unknown = new ArrayList<>();
        object.fieldNames().forEachRemaining(name -> {
            if (!allowed.contains(name)) {
                unknown.add(name);
            }
        });
        if (!unknown.isEmpty()) {
            throw error("ONTOLOGY_CONSTRUCT_UNSUPPORTED",
                "unsupported construct field(s): " + String.join(", ", unknown),
                path + "." + unknown.getFirst());
        }
    }

    private static String requireRequestField(String value, String field) {
        if (value == null || value.isBlank()) {
            throw error("SCHEMA_REQUEST_INVALID", "missing or blank " + field, field);
        }
        return value;
    }

    private static void requireDigest(String value, String field) {
        if (value == null || !SHA256.matcher(value).matches()) {
            throw error("SCHEMA_REQUEST_INVALID",
                field + " must be 64 lowercase hexadecimal characters", field);
        }
    }

    private static ObjectNode requireObject(JsonNode node, String path) {
        if (node == null || !node.isObject()) {
            throw error("ONTOLOGY_IR_MALFORMED", "expected JSON object", path);
        }
        return (ObjectNode) node;
    }

    private static ArrayNode requireArray(JsonNode node, String path) {
        if (node == null || !node.isArray()) {
            throw error("ONTOLOGY_IR_MALFORMED", "expected JSON array", path);
        }
        return (ArrayNode) node;
    }

    private static String requireText(JsonNode node, String path) {
        if (node == null || node.isNull() || !node.isTextual()) {
            throw error("ONTOLOGY_IR_MALFORMED", "expected non-blank string", path);
        }
        String value = node.asText();
        if (value.isBlank()) {
            throw error("ONTOLOGY_IR_MALFORMED", "expected non-blank string", path);
        }
        return value;
    }

    private static String textOrNull(JsonNode node, String path) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw error("ONTOLOGY_IR_MALFORMED", "expected string", path);
        }
        return node.asText();
    }

    private static String label(JsonNode node, String fallback, String path) {
        if (node == null || node.isNull()) {
            return fallback;
        }
        if (!node.isTextual()) {
            throw error("ONTOLOGY_IR_MALFORMED", "label must be a string", path);
        }
        String value = node.asText();
        return value.isBlank() ? fallback : value;
    }

    private static String description(JsonNode node, String path) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw error("ONTOLOGY_IR_MALFORMED", "description must be a string or null", path);
        }
        String value = node.asText();
        return value.isBlank() ? null : value;
    }

    private static List<String> aliases(JsonNode node, String path) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        ArrayNode array = requireArray(node, path);
        TreeSet<String> result = new TreeSet<>();
        int index = 0;
        for (JsonNode item : array) {
            String itemPath = path + "[" + index + "]";
            if (!item.isTextual()) {
                throw error("ONTOLOGY_IR_MALFORMED", "alias must be a string", itemPath);
            }
            String value = item.asText().strip();
            if (value.isEmpty()) {
                throw error("ONTOLOGY_IR_MALFORMED", "alias must not be blank", itemPath);
            }
            result.add(value);
            index++;
        }
        return List.copyOf(result);
    }

    private static void readStringArray(JsonNode node, String path, Set<String> target,
                                        boolean trim) {
        if (node == null || node.isNull()) {
            return;
        }
        ArrayNode array = requireArray(node, path);
        int index = 0;
        for (JsonNode item : array) {
            String itemPath = path + "[" + index + "]";
            if (!item.isTextual()) {
                throw error("ONTOLOGY_IR_MALFORMED", "expected string", itemPath);
            }
            String value = trim ? item.asText().strip() : item.asText();
            if (value.isEmpty()) {
                throw error("ONTOLOGY_IR_MALFORMED", "value must not be blank", itemPath);
            }
            target.add(value);
            index++;
        }
    }

    private static void readDomain(JsonNode node, String path, Set<String> target) {
        if (node == null || node.isNull()) {
            throw error("ONTOLOGY_IR_MALFORMED", "domain is required", path);
        }
        if (node.isTextual()) {
            String value = node.asText().strip();
            if (value.isEmpty()) {
                throw error("ONTOLOGY_IR_MALFORMED", "domain must not be blank", path);
            }
            target.add(value);
            return;
        }
        readStringArray(node, path, target, true);
    }

    private static SchemaCompileException error(String code, String message, String field) {
        return new SchemaCompileException(code, message, field);
    }
}
