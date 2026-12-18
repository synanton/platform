package org.synanton.syntology.domain.service;

import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.shacl.ShaclValidator;
import org.apache.jena.shacl.Shapes;
import org.apache.jena.shacl.ValidationReport;
import org.apache.jena.shacl.validation.ReportEntry;
import org.springframework.stereotype.Component;
import org.synanton.syntology.domain.model.EntityType;
import org.synanton.syntology.domain.model.RelationType;
import org.synanton.syntology.domain.model.ontology.OntologyDraft;
import org.synanton.syntology.domain.model.ontology.OntologyDraftClass;
import org.synanton.syntology.domain.model.ontology.OntologyDraftConstraint;
import org.synanton.syntology.domain.model.ontology.OntologyDraftDiagnostic;
import org.synanton.syntology.domain.model.ontology.OntologyDraftProperty;
import org.synanton.syntology.domain.model.ontology.OntologyDraftSnapshot;
import org.synanton.syntology.domain.model.schema.ClassSchema;
import org.synanton.syntology.domain.model.schema.OntologyMeta;
import org.synanton.syntology.domain.model.schema.OntologySchemaIr;
import org.synanton.syntology.domain.model.schema.PropertySchema;
import org.synanton.syntology.domain.model.schema.RelationSchema;
import org.synanton.syntology.infra.jena.ShaclRuntimeMapper;
import org.synanton.syntology.infra.jena.TboxRuntimeMapper;
import org.synanton.syntology.infra.schema.SchemaUris;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Executes canonical draft structural, lint, and SHACL validation against one immutable snapshot. */
@Component
public class OntologyDraftValidationExecutor {
    private final OntologyDraftValidator draftValidator;
    private final OntologyLintService lintService;
    private final ShaclRuntimeMapper shaclRuntimeMapper;
    private final TboxRuntimeMapper tboxRuntimeMapper;

    public OntologyDraftValidationExecutor(
            OntologyDraftValidator draftValidator,
            OntologyLintService lintService,
            ShaclRuntimeMapper shaclRuntimeMapper,
            TboxRuntimeMapper tboxRuntimeMapper
    ) {
        this.draftValidator = draftValidator;
        this.lintService = lintService;
        this.shaclRuntimeMapper = shaclRuntimeMapper;
        this.tboxRuntimeMapper = tboxRuntimeMapper;
    }

    public List<OntologyDraftDiagnostic> validate(OntologyDraftSnapshot snapshot) {
        List<OntologyDraftDiagnostic> diagnostics = new ArrayList<>();
        OntologyDraft draft = new OntologyDraft(
                "validation", snapshot.ontologyId(), "validation", snapshot.draftRevision(),
                snapshot.name(), snapshot.description(), snapshot.namespaces(),
                snapshot.classes(), snapshot.properties(),
                "validation", "validation", Instant.EPOCH, Instant.EPOCH);
        List<OntologyDraftDiagnostic> structural = draftValidator.validate(draft);
        diagnostics.addAll(structural);
        diagnostics.addAll(lint(snapshot));
        if (structural.isEmpty()) {
            diagnostics.addAll(shacl(snapshot));
        }
        return OntologyDraftDiagnostic.sorted(diagnostics.stream().distinct().toList());
    }

    private List<OntologyDraftDiagnostic> lint(OntologyDraftSnapshot snapshot) {
        List<EntityType> entities = snapshot.classes().stream()
                .map(entry -> new EntityType(entry.uri(), entry.label(), entry.superTypes(), Map.of()))
                .toList();
        List<RelationType> relations = snapshot.properties().stream()
                .map(entry -> new RelationType(
                        entry.uri(), entry.label(), entry.domain(), entry.range()))
                .toList();
        Map<String, Object> result = lintService.lint(entities, relations);
        List<OntologyDraftDiagnostic> diagnostics = new ArrayList<>();
        if (result.get("violations") instanceof List<?> violations) {
            for (Object item : violations) {
                if (item instanceof OntologyLintService.Violation violation) {
                    diagnostics.add(new OntologyDraftDiagnostic(
                            "duplicate_entity_label", "/classes", violation.focusNode(),
                            violation.resultMessage(),
                            "Use distinct class labels or keep the shared label as aliases."));
                }
            }
        }
        if (result.get("orphans") instanceof List<?> orphans) {
            for (Object orphan : orphans) {
                diagnostics.add(new OntologyDraftDiagnostic(
                        "orphan_supertype", "/classes", String.valueOf(orphan),
                        "Class references an undeclared supertype",
                        "Declare the supertype class or remove the reference."));
            }
        }
        return diagnostics;
    }

    private List<OntologyDraftDiagnostic> shacl(OntologyDraftSnapshot snapshot) {
        try {
            OntologySchemaIr ir = toSchemaIr(snapshot);
            Model shapeModel = shaclRuntimeMapper.toModel(ir);
            Shapes shapes = Shapes.parse(shapeModel);
            tboxRuntimeMapper.toModel(ir);
            Model dataModel = probeModel(snapshot);
            ValidationReport report = ShaclValidator.get().validate(shapes, dataModel.getGraph());
            List<OntologyDraftDiagnostic> diagnostics = new ArrayList<>();
            for (ReportEntry entry : report.getEntries()) {
                diagnostics.add(new OntologyDraftDiagnostic(
                        "shacl_violation",
                        entry.resultPath() == null ? "/shacl" : entry.resultPath().toString(),
                        entry.focusNode() == null ? snapshot.ontologyId() : entry.focusNode().toString(),
                        entry.message() == null ? "SHACL validation failed" : entry.message(),
                        "Resolve the constraint reported by the canonical SHACL validator."));
            }
            return diagnostics;
        } catch (RuntimeException failure) {
            return List.of(new OntologyDraftDiagnostic(
                    "shacl_compilation_failed", "/shacl", snapshot.ontologyId(),
                    "Draft constraints could not be compiled into SHACL shapes: "
                            + safeMessage(failure),
                    "Correct the unsupported or conflicting draft constraint."));
        }
    }

    private static Model probeModel(OntologyDraftSnapshot snapshot) {
        Model model = ModelFactory.createDefaultModel();
        Map<String, OntologyDraftClass> classesByUri = new HashMap<>();
        for (OntologyDraftClass classEntry : snapshot.classes()) {
            classesByUri.put(classEntry.uri(), classEntry);
        }
        int index = 0;
        for (OntologyDraftClass classEntry : snapshot.classes()) {
            Resource node = model.createResource("urn:synanton:validation-probe:" + index++);
            addClassTypes(model, node, classEntry.uri(), classesByUri, new HashSet<>());
            for (OntologyDraftProperty property : snapshot.properties()) {
                if (!classEntry.uri().equals(property.domain())) {
                    continue;
                }
                addProbeValues(model, node, property);
            }
        }
        return model;
    }

    private static void addClassTypes(
            Model model, Resource node, String classUri,
            Map<String, OntologyDraftClass> classesByUri, Set<String> visited) {
        if (!visited.add(classUri)) {
            return;
        }
        node.addProperty(org.apache.jena.vocabulary.RDF.type, model.createResource(classUri));
        OntologyDraftClass classEntry = classesByUri.get(classUri);
        if (classEntry != null) {
            for (String superType : classEntry.superTypes()) {
                addClassTypes(model, node, superType, classesByUri, visited);
            }
        }
    }

    private static void addProbeValues(
            Model model, Resource node, OntologyDraftProperty property) {
        String datatype = null;
        Integer minCount = null;
        Integer maxCount = null;
        List<String> allowedValues = new ArrayList<>();
        for (OntologyDraftConstraint constraint : property.constraints()) {
            switch (constraint.type()) {
                case "datatype" -> datatype = constraint.value();
                case "minCount" -> minCount = Integer.valueOf(constraint.value());
                case "maxCount" -> maxCount = Integer.valueOf(constraint.value());
                case "allowedValue" -> allowedValues.add(constraint.value());
                default -> throw new IllegalStateException(
                        "Unsupported draft constraint: " + constraint.type());
            }
        }
        if (datatype == null && minCount == null && maxCount == null && allowedValues.isEmpty()) {
            return;
        }
        if (maxCount != null && maxCount == 0) {
            return;
        }
        Property predicate = model.createProperty(property.uri());
        String datatypeIri = datatype == null ? null : SchemaUris.XSD + datatype;
        int required = minCount == null || minCount == 0 ? 1 : minCount;
        List<String> values = new ArrayList<>();
        if (!allowedValues.isEmpty()) {
            values.addAll(allowedValues);
            while (values.size() < required) {
                values.add(allowedValues.getFirst());
            }
        } else {
            for (int valueIndex = 0; valueIndex < required; valueIndex++) {
                values.add(probeValue(datatype, valueIndex));
            }
        }
        if (maxCount != null && values.size() > maxCount) {
            values = values.subList(0, maxCount);
        }
        for (String value : values) {
            node.addProperty(predicate, typedLiteral(model, value, datatypeIri));
        }
    }

    private static String probeValue(String datatype, int index) {
        if (datatype == null) {
            return "probe-" + index;
        }
        return switch (datatype) {
            case "integer" -> Integer.toString(index + 1);
            case "decimal" -> (index + 1) + ".0";
            case "boolean" -> index % 2 == 0 ? "true" : "false";
            case "dateTime" -> "2000-01-01T00:00:" + String.format("%02d", index % 60) + "Z";
            case "anyURI" -> "urn:synanton:validation-value:" + index;
            default -> "probe-" + index;
        };
    }

    private static RDFNode typedLiteral(Model model, String value, String datatypeIri) {
        if (datatypeIri == null || datatypeIri.isBlank()) {
            return model.createLiteral(value);
        }
        return model.createTypedLiteral(value, datatypeIri);
    }

    private static OntologySchemaIr toSchemaIr(OntologyDraftSnapshot snapshot) {
        String namespace = snapshot.namespaces().isEmpty()
                ? "http://synanton.example/ontology/" + snapshot.ontologyId() + "#"
                : snapshot.namespaces().getFirst();
        OntologyMeta meta = new OntologyMeta(
                snapshot.ontologyId(), namespace, "ont", snapshot.name(), snapshot.description());
        List<ClassSchema> classes = new ArrayList<>();
        for (var classEntry : snapshot.classes()) {
            List<PropertySchema> properties = new ArrayList<>();
            for (OntologyDraftProperty property : snapshot.properties()) {
                if (!classEntry.uri().equals(property.domain())) {
                    continue;
                }
                properties.add(toPropertySchema(property));
            }
            classes.add(new ClassSchema(classEntry.uri(), classEntry.label(),
                    classEntry.superTypes(), properties));
        }
        List<RelationSchema> relations = snapshot.properties().stream()
                .map(property -> new RelationSchema(
                        property.uri(), property.label(), property.domain(), property.range()))
                .toList();
        return new OntologySchemaIr(meta, classes, relations);
    }

    private static PropertySchema toPropertySchema(OntologyDraftProperty property) {
        String datatype = null;
        Integer minCount = null;
        Integer maxCount = null;
        List<String> allowedValues = new ArrayList<>();
        for (OntologyDraftConstraint constraint : property.constraints()) {
            switch (constraint.type()) {
                case "datatype" -> datatype = "xsd:" + constraint.value();
                case "minCount" -> minCount = Integer.valueOf(constraint.value());
                case "maxCount" -> maxCount = Integer.valueOf(constraint.value());
                case "allowedValue" -> allowedValues.add(constraint.value());
                default -> throw new IllegalStateException(
                        "Unsupported draft constraint: " + constraint.type());
            }
        }
        return new PropertySchema(
                property.label(), property.uri(), datatype, minCount, maxCount, allowedValues);
    }

    private static String safeMessage(Throwable failure) {
        String message = failure.getMessage() == null ? failure.getClass().getSimpleName()
                : failure.getMessage().replaceAll("\\s+", " ").trim();
        return message.length() > 300 ? message.substring(0, 300) : message;
    }

    public record ValidationOutcome(
            org.synanton.syntology.domain.model.ontology.OntologyDraftValidationOutcome outcome,
            List<OntologyDraftDiagnostic> diagnostics
    ) {
    }
}
