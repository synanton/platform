package org.synanton.syntology.domain.service;

import org.apache.jena.rdf.model.Literal;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.rdf.model.StmtIterator;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.riot.RiotException;
import org.apache.jena.vocabulary.OWL;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.springframework.stereotype.Component;
import org.synanton.syntology.domain.model.ontology.OntologyDraftClass;
import org.synanton.syntology.domain.model.ontology.OntologyDraftConstraint;
import org.synanton.syntology.domain.model.ontology.OntologyDraftDiagnostic;
import org.synanton.syntology.domain.model.ontology.OntologyDraftProperty;
import org.synanton.syntology.domain.model.ontology.ParsedOntologyImport;
import org.synanton.syntology.domain.model.schema.ClassSchema;
import org.synanton.syntology.domain.model.schema.OntologySchemaIr;
import org.synanton.syntology.domain.model.schema.PropertySchema;
import org.synanton.syntology.domain.model.schema.RelationSchema;
import org.synanton.syntology.infra.schema.SchemaBundleUnpacker;
import org.synanton.syntology.infra.schema.SchemaUris;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Explicit supported ontology-artifact import mapping into mutable draft content. */
@Component
public class OntologyArtifactParser {
    public static final String FORMAT_TURTLE = "turtle";
    public static final String FORMAT_HCL = "hcl";
    public static final List<String> SUPPORTED_FORMATS = List.of(FORMAT_TURTLE, FORMAT_HCL);

    private static final String XSD_NS = "http://www.w3.org/2001/XMLSchema#";

    private final SchemaLoadService schemaLoadService;

    public OntologyArtifactParser(SchemaLoadService schemaLoadService) {
        this.schemaLoadService = schemaLoadService;
    }

    public ParsedOntologyImport parse(String format, byte[] bytes, String filename, String entry) {
        String normalized = format == null ? "" : format.trim().toLowerCase(Locale.ROOT);
        if (FORMAT_TURTLE.equals(normalized)) {
            return parseTurtle(bytes);
        }
        if (FORMAT_HCL.equals(normalized)) {
            return parseHcl(bytes, filename, entry);
        }
        throw new OntologyImportFormatException(format, SUPPORTED_FORMATS);
    }

    private ParsedOntologyImport parseTurtle(byte[] bytes) {
        Model model = ModelFactory.createDefaultModel();
        try {
            RDFDataMgr.read(model, new ByteArrayInputStream(bytes), Lang.TURTLE);
        } catch (RiotException malformed) {
            throw OntologyImportException.single(
                    "malformed_turtle",
                    "Turtle artifact could not be parsed: " + safeMessage(malformed),
                    "Provide a syntactically valid Turtle document.");
        } catch (RuntimeException malformed) {
            throw OntologyImportException.single(
                    "malformed_turtle",
                    "Turtle artifact could not be parsed: " + safeMessage(malformed),
                    "Provide a syntactically valid Turtle document.");
        }
        try {
            return mapTurtle(model);
        } finally {
            model.close();
        }
    }

    private ParsedOntologyImport mapTurtle(Model model) {
        List<OntologyDraftDiagnostic> diagnostics = new ArrayList<>();
        Set<String> classUris = new TreeSet<>();
        Set<String> propertyUris = new TreeSet<>();
        Set<String> ontologyUris = new TreeSet<>();
        Set<String> unsupportedTypes = new LinkedHashSet<>();
        Set<String> unsupportedStatements = new LinkedHashSet<>();
        StmtIterator types = model.listStatements(null, RDF.type, (RDFNode) null);
        while (types.hasNext()) {
            Statement statement = types.nextStatement();
            if (!statement.getSubject().isURIResource()) {
                unsupportedTypes.add("blank-node rdf:type " + statement.getObject());
                continue;
            }
            if (!statement.getObject().isResource() || statement.getObject().asResource().isAnon()) {
                unsupportedTypes.add(String.valueOf(statement.getObject()));
                continue;
            }
            String subject = statement.getSubject().getURI();
            String type = statement.getObject().asResource().getURI();
            if (RDFS.Class.getURI().equals(type) || OWL.Class.getURI().equals(type)) {
                classUris.add(subject);
            } else if (RDF.Property.getURI().equals(type) || OWL.ObjectProperty.getURI().equals(type)) {
                propertyUris.add(subject);
            } else if (OWL.Ontology.getURI().equals(type)) {
                ontologyUris.add(subject);
            } else {
                unsupportedTypes.add(type);
            }
        }
        StmtIterator statements = model.listStatements();
        while (statements.hasNext()) {
            Statement statement = statements.nextStatement();
            if (RDF.type.equals(statement.getPredicate())) {
                continue;
            }
            if (!statement.getSubject().isURIResource()) {
                unsupportedStatements.add("blank-node statement " + statement.getPredicate().getURI());
                continue;
            }
            String subject = statement.getSubject().getURI();
            String predicate = statement.getPredicate().getURI();
            boolean classSubject = classUris.contains(subject);
            boolean propertySubject = propertyUris.contains(subject);
            boolean ontologySubject = ontologyUris.contains(subject);
            boolean allowed = (classSubject && (RDFS.label.getURI().equals(predicate)
                    || RDFS.comment.getURI().equals(predicate)
                    || RDFS.subClassOf.getURI().equals(predicate)))
                    || (propertySubject && (RDFS.label.getURI().equals(predicate)
                    || RDFS.comment.getURI().equals(predicate)
                    || RDFS.domain.getURI().equals(predicate)
                    || RDFS.range.getURI().equals(predicate)))
                    || (ontologySubject && (RDFS.label.getURI().equals(predicate)
                    || RDFS.comment.getURI().equals(predicate)));
            if (!allowed) {
                unsupportedStatements.add(subject + "|" + predicate);
            }
        }
        for (String type : unsupportedTypes) {
            diagnostics.add(error("unsupported_construct", "/import/types", type,
                    "Unsupported RDF type in ontology import: " + type,
                    "Remove unsupported axioms or import through a supported HCL bundle."));
        }
        for (String statement : unsupportedStatements) {
            String[] parts = statement.split("\\|", 2);
            diagnostics.add(error("unsupported_construct", "/import/statements", parts.length > 1 ? parts[1] : statement,
                    "Unsupported or misplaced RDF statement: " + statement,
                    "Use only supported RDFS/OWL class and property declarations."));
        }
        if (ontologyUris.size() > 1) {
            diagnostics.add(error("multiple_ontology_headers", "/import/ontology", null,
                    "Multiple owl:Ontology resources are not supported",
                    "Keep one ontology header resource."));
        }
        String name = null;
        String description = null;
        if (ontologyUris.size() == 1) {
            Resource ontology = model.createResource(ontologyUris.iterator().next());
            List<String> labels = literals(model, ontology, RDFS.label, diagnostics,
                    "/import/ontology/label", ontologyUris.iterator().next());
            if (labels.size() > 1) {
                diagnostics.add(error("multiple_ontology_labels", "/import/ontology/label",
                        ontologyUris.iterator().next(), "Ontology header has multiple labels",
                        "Keep one ontology label."));
            }
            name = labels.isEmpty() ? null : labels.getFirst();
            List<String> comments = literals(model, ontology, RDFS.comment, diagnostics,
                    "/import/ontology/comment", ontologyUris.iterator().next());
            if (comments.size() > 1) {
                diagnostics.add(error("multiple_annotation_values", "/import/ontology/comment",
                        ontologyUris.iterator().next(), "Ontology header has multiple comments",
                        "Keep one ontology description."));
            }
            description = comments.isEmpty() ? null : comments.getFirst();
        }

        List<OntologyDraftClass> classes = new ArrayList<>();
        for (String uri : classUris) {
            String basePath = "/import/classes/" + uri;
            List<String> labels = preferredLabels(literals(model, model.createResource(uri), RDFS.label,
                    diagnostics, basePath + "/label", uri), uri);
            String label = labels.isEmpty() ? localName(uri) : labels.getFirst();
            List<String> aliases = labels.size() > 1 ? labels.subList(1, labels.size()) : List.of();
            List<String> superTypes = resourceValues(model, model.createResource(uri),
                    RDFS.subClassOf, diagnostics, basePath + "/superTypes", uri, "invalid_supertype");
            Map<String, String> annotations = commentAnnotation(model, uri, diagnostics, basePath);
            classes.add(new OntologyDraftClass(uri, label, aliases, superTypes, annotations));
        }
        List<OntologyDraftProperty> properties = new ArrayList<>();
        for (String uri : propertyUris) {
            String basePath = "/import/properties/" + uri;
            List<String> labels = preferredLabels(literals(model, model.createResource(uri), RDFS.label,
                    diagnostics, basePath + "/label", uri), uri);
            String label = labels.isEmpty() ? localName(uri) : labels.getFirst();
            List<String> aliases = labels.size() > 1 ? labels.subList(1, labels.size()) : List.of();
            String domain = singleResourceValue(model, model.createResource(uri), RDFS.domain,
                    diagnostics, basePath + "/domain", uri, "invalid_domain", "multiple_domain");
            String range = singleResourceValue(model, model.createResource(uri), RDFS.range,
                    diagnostics, basePath + "/range", uri, "invalid_range", "multiple_range");
            Map<String, String> annotations = commentAnnotation(model, uri, diagnostics, basePath);
            properties.add(new OntologyDraftProperty(
                    uri, label, aliases, domain, range, annotations, List.of()));
        }
        if (classes.isEmpty() && properties.isEmpty()) {
            diagnostics.add(error("empty_import", "/import", null,
                    "Artifact contains no supported classes or properties",
                    "Import a Turtle/HCL artifact declaring classes or properties."));
        }
        if (!diagnostics.isEmpty()) {
            throw new OntologyImportException(OntologyDraftDiagnostic.sorted(diagnostics));
        }
        List<String> namespaces = model.getNsPrefixMap().values().stream()
                .distinct().sorted().toList();
        return new ParsedOntologyImport(
                name, description, namespaces, classes, properties);
    }

    private ParsedOntologyImport parseHcl(byte[] bytes, String filename, String entry) {
        Path bundle = null;
        try {
            String safeFilename = (filename == null || filename.isBlank())
                    ? "schema.hcl" : Path.of(filename).getFileName().toString();
            Path bundleRoot;
            String entryFile;
            if (safeFilename.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                bundleRoot = SchemaBundleUnpacker.unpackZip(
                        bytes, 8L * 1024 * 1024, 200);
                bundle = bundleRoot;
                entryFile = entry == null || entry.isBlank() ? "schema.hcl" : entry;
            } else {
                entryFile = entry == null || entry.isBlank() ? safeFilename : entry;
                bundleRoot = SchemaBundleUnpacker.writeFiles(Map.of(entryFile, bytes));
                bundle = bundleRoot;
            }
            OntologySchemaIr ir = schemaLoadService.compile(bundleRoot, entryFile);
            return mapHcl(ir);
        } catch (OntologyImportException structured) {
            throw structured;
        } catch (IOException | IllegalArgumentException malformed) {
            throw OntologyImportException.single(
                    "malformed_hcl_bundle",
                    "HCL schema bundle could not be parsed: " + safeMessage(malformed),
                    "Provide a valid HCL schema bundle with a readable entry file.");
        } catch (RuntimeException malformed) {
            throw OntologyImportException.single(
                    "malformed_hcl_bundle",
                    "HCL schema bundle could not be parsed: " + safeMessage(malformed),
                    "Provide a valid HCL schema bundle with supported constructs.");
        } finally {
            deleteRecursively(bundle);
        }
    }

    private ParsedOntologyImport mapHcl(OntologySchemaIr ir) {
        List<OntologyDraftDiagnostic> diagnostics = new ArrayList<>();
        String namespace = SchemaUris.namespace(ir.ontology());
        List<OntologyDraftClass> classes = new ArrayList<>();
        List<OntologyDraftProperty> properties = new ArrayList<>();
        for (ClassSchema classSchema : ir.classes()) {
            String uri = SchemaUris.classIri(ir.ontology(), classSchema.id());
            List<String> superTypes = new ArrayList<>();
            for (String superType : classSchema.superTypes()) {
                superTypes.add(SchemaUris.classIri(ir.ontology(), superType));
            }
            classes.add(new OntologyDraftClass(
                    uri, nonBlank(classSchema.label(), classSchema.id()),
                    List.of(), superTypes, Map.of()));
            for (PropertySchema property : classSchema.properties()) {
                if (property.path() == null || property.path().isBlank()) {
                    diagnostics.add(error("missing_property_path",
                            "/import/classes/" + classSchema.id() + "/properties/" + property.name(),
                            property.name(), "HCL class property has no path",
                            "Provide an explicit property path."));
                    continue;
                }
                String propertyUri = SchemaUris.expand(ir.ontology(), property.path());
                List<OntologyDraftConstraint> constraints = new ArrayList<>();
                if (property.datatype() != null && !property.datatype().isBlank()) {
                    String datatype = normalizedDatatype(ir, property.datatype());
                    if (datatype == null) {
                        diagnostics.add(error("unsupported_datatype",
                                "/import/properties/" + propertyUri + "/datatype",
                                property.datatype(), "Unsupported HCL datatype: " + property.datatype(),
                                "Use string, integer, boolean, decimal, dateTime, or anyURI."));
                    } else {
                        constraints.add(new OntologyDraftConstraint("datatype", datatype));
                    }
                }
                if (property.minCount() != null) {
                    constraints.add(new OntologyDraftConstraint(
                            "minCount", Integer.toString(property.minCount())));
                }
                if (property.maxCount() != null) {
                    constraints.add(new OntologyDraftConstraint(
                            "maxCount", Integer.toString(property.maxCount())));
                }
                properties.add(new OntologyDraftProperty(
                        propertyUri, property.name(), List.of(), uri, null, Map.of(), constraints));
            }
        }
        for (RelationSchema relation : ir.relations()) {
            String uri = SchemaUris.classIri(ir.ontology(), relation.id());
            String domainRef = hclSingleReference(
                    relation.domain(), diagnostics,
                    "/import/properties/" + uri + "/domain", uri, "multiple_domain");
            String rangeRef = hclSingleReference(
                    relation.range(), diagnostics,
                    "/import/properties/" + uri + "/range", uri, "multiple_range");
            String domain = domainRef == null ? null : SchemaUris.classIri(ir.ontology(), domainRef);
            String range = rangeRef == null ? null : SchemaUris.classIri(ir.ontology(), rangeRef);
            properties.add(new OntologyDraftProperty(
                    uri, nonBlank(relation.label(), relation.id()), List.of(),
                    domain, range, Map.of(), List.of()));
        }
        if (classes.isEmpty() && properties.isEmpty()) {
            diagnostics.add(error("empty_import", "/import", null,
                    "HCL schema contains no supported classes or properties",
                    "Import a schema with classes or relations."));
        }
        if (!diagnostics.isEmpty()) {
            throw new OntologyImportException(OntologyDraftDiagnostic.sorted(diagnostics));
        }
        String name = ir.ontology() == null ? null : ir.ontology().label();
        String description = ir.ontology() == null ? null : ir.ontology().description();
        return new ParsedOntologyImport(
                name, description, List.of(namespace), classes, properties);
    }

    private static String hclSingleReference(
            String value, List<OntologyDraftDiagnostic> diagnostics,
            String path, String term, String multipleCode) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        if (normalized.startsWith("[") && normalized.endsWith("]")) {
            String inside = normalized.substring(1, normalized.length() - 1).trim();
            if (inside.isEmpty()) {
                return null;
            }
            List<String> parts = java.util.Arrays.stream(inside.split(","))
                    .map(String::trim)
                    .filter(part -> !part.isEmpty())
                    .toList();
            if (parts.size() != 1) {
                diagnostics.add(error(multipleCode, path, term,
                        "Multiple HCL relation endpoint values are not supported",
                        "Keep exactly one domain/range class reference."));
                return null;
            }
            normalized = parts.getFirst();
        }
        if (normalized.length() >= 2 && normalized.startsWith("\"")
                && normalized.endsWith("\"")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        return normalized;
    }

    private static String normalizedDatatype(OntologySchemaIr ir, String datatype) {
        String trimmed = datatype.trim();
        if (OntologyDraftValidator.SUPPORTED_DATATYPES.contains(trimmed)) {
            return trimmed;
        }
        String expanded = SchemaUris.expand(ir.ontology(), trimmed);
        if (expanded == null || !expanded.startsWith(XSD_NS)) {
            return null;
        }
        String local = expanded.substring(XSD_NS.length());
        return OntologyDraftValidator.SUPPORTED_DATATYPES.contains(local) ? local : null;
    }

    private static Map<String, String> commentAnnotation(
            Model model, String uri, List<OntologyDraftDiagnostic> diagnostics, String basePath) {
        List<String> comments = literals(model, model.createResource(uri), RDFS.comment,
                diagnostics, basePath + "/annotations", uri);
        if (comments.isEmpty()) {
            return Map.of();
        }
        if (comments.size() > 1) {
            diagnostics.add(error("multiple_annotation_values", basePath + "/annotations",
                    uri, "Multiple rdfs:comment values are not supported for draft import",
                    "Keep one rdfs:comment value."));
        }
        Map<String, String> annotations = new LinkedHashMap<>();
        annotations.put("rdfs:comment", comments.getFirst());
        return annotations;
    }

    private static List<String> preferredLabels(List<String> labels, String uri) {
        if (labels.size() < 2) {
            return labels;
        }
        String expected = localName(uri);
        List<String> ordered = new ArrayList<>(labels);
        ordered.sort(Comparator.comparing((String label) -> !label.equalsIgnoreCase(expected))
                .thenComparing(Comparator.naturalOrder()));
        return List.copyOf(ordered);
    }

    private static List<String> literals(
            Model model, Resource subject, Property predicate,
            List<OntologyDraftDiagnostic> diagnostics, String path, String term) {
        TreeSet<String> values = new TreeSet<>();
        StmtIterator statements = model.listStatements(subject, predicate, (RDFNode) null);
        while (statements.hasNext()) {
            Statement statement = statements.nextStatement();
            if (!statement.getObject().isLiteral()) {
                diagnostics.add(error("invalid_literal", path, term,
                        "Value for " + localName(predicate.getURI()) + " must be a literal",
                        "Use a plain or language-tagged literal."));
                continue;
            }
            Literal literal = statement.getObject().asLiteral();
            values.add(literal.getString());
        }
        return List.copyOf(values);
    }

    private static List<String> resourceValues(
            Model model, Resource subject, Property predicate,
            List<OntologyDraftDiagnostic> diagnostics, String path, String term, String invalidCode) {
        TreeSet<String> values = new TreeSet<>();
        StmtIterator statements = model.listStatements(subject, predicate, (RDFNode) null);
        while (statements.hasNext()) {
            Statement statement = statements.nextStatement();
            RDFNode object = statement.getObject();
            if (!object.isResource() || object.asResource().isAnon()
                    || !object.asResource().isURIResource()) {
                diagnostics.add(error(invalidCode, path, term,
                        "Value for " + localName(predicate.getURI()) + " must be a URI resource",
                        "Reference a declared class URI."));
                continue;
            }
            values.add(object.asResource().getURI());
        }
        return List.copyOf(values);
    }

    private static String singleResourceValue(
            Model model, Resource subject, Property predicate,
            List<OntologyDraftDiagnostic> diagnostics, String path, String term,
            String invalidCode, String multipleCode) {
        List<String> values = resourceValues(
                model, subject, predicate, diagnostics, path, term, invalidCode);
        if (values.size() > 1) {
            diagnostics.add(error(multipleCode, path, term,
                    "Multiple " + localName(predicate.getURI()) + " values are not supported",
                    "Keep exactly one domain/range declaration."));
        }
        return values.isEmpty() ? null : values.getFirst();
    }

    private static String nonBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String localName(String uri) {
        int hash = uri.lastIndexOf('#');
        int slash = uri.lastIndexOf('/');
        int colon = uri.lastIndexOf(':');
        int split = Math.max(hash, Math.max(slash, colon));
        return split >= 0 && split < uri.length() - 1 ? uri.substring(split + 1) : uri;
    }

    private static String safeMessage(Throwable failure) {
        String message = failure.getMessage() == null ? failure.getClass().getSimpleName()
                : failure.getMessage().replaceAll("\\s+", " ").trim();
        return message.length() > 400 ? message.substring(0, 400) : message;
    }

    private static OntologyDraftDiagnostic error(
            String code, String path, String term, String message, String remediation) {
        return new OntologyDraftDiagnostic(code, path, term, message, remediation);
    }

    private static void deleteRecursively(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (var paths = Files.walk(root)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Best-effort temporary bundle cleanup.
                }
            });
        } catch (IOException ignored) {
            // Best-effort temporary bundle cleanup.
        }
    }
}
