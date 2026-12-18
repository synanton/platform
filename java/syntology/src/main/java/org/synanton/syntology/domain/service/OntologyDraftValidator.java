package org.synanton.syntology.domain.service;

import org.springframework.stereotype.Component;
import org.synanton.syntology.domain.model.ontology.OntologyDraft;
import org.synanton.syntology.domain.model.ontology.OntologyDraftClass;
import org.synanton.syntology.domain.model.ontology.OntologyDraftConstraint;
import org.synanton.syntology.domain.model.ontology.OntologyDraftDiagnostic;
import org.synanton.syntology.domain.model.ontology.OntologyDraftProperty;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Deterministic structural validation for the supported ontology-draft authoring subset. */
@Component
public class OntologyDraftValidator {
    public static final int MAX_CLASSES = 500;
    public static final int MAX_PROPERTIES = 500;
    public static final int MAX_NAMESPACES = 32;
    public static final int MAX_ALIASES = 32;
    public static final int MAX_ANNOTATIONS = 32;
    public static final int MAX_SUPERTYPES = 32;
    public static final int MAX_CONSTRAINTS = 16;
    public static final Set<String> SUPPORTED_CONSTRAINTS = Set.of(
            "datatype", "minCount", "maxCount", "allowedValue");
    public static final Set<String> SUPPORTED_DATATYPES = Set.of(
            "string", "integer", "boolean", "decimal", "dateTime", "anyURI");

    private static final Pattern IDENTIFIER = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._:-]{0,63}$");
    private static final Set<String> URI_SCHEMES = Set.of("http", "https", "urn");

    public List<OntologyDraftDiagnostic> validate(OntologyDraft draft) {
        List<OntologyDraftDiagnostic> diagnostics = new ArrayList<>();
        validateMetadata(draft, diagnostics);
        Map<String, String> termPaths = new LinkedHashMap<>();
        Map<String, Integer> classIndexes = new LinkedHashMap<>();
        validateClasses(draft.classes(), termPaths, classIndexes, diagnostics);
        validateClassReferences(draft.classes(), classIndexes, diagnostics);
        validateProperties(draft.properties(), termPaths, classIndexes.keySet(), diagnostics);
        validateInheritanceCycles(draft.classes(), classIndexes, diagnostics);
        return OntologyDraftDiagnostic.sorted(diagnostics);
    }

    public static boolean isValidOntologyId(String ontologyId) {
        return ontologyId != null && IDENTIFIER.matcher(ontologyId).matches();
    }

    private static void validateMetadata(OntologyDraft draft, List<OntologyDraftDiagnostic> diagnostics) {
        if (!isValidOntologyId(draft.ontologyId())) {
            diagnostics.add(error("invalid_ontology_id", "/ontologyId", draft.ontologyId(),
                    "Ontology id must be a URI-safe identifier of at most 64 characters",
                    "Use letters, digits, '.', '_', ':' or '-' and start with a letter or digit."));
        }
        if (draft.name() == null || draft.name().isBlank()) {
            diagnostics.add(error("name_required", "/name", null,
                    "Ontology name is required", "Provide a non-blank ontology name."));
        } else if (draft.name().length() > 255) {
            diagnostics.add(error("name_too_long", "/name", null,
                    "Ontology name exceeds 255 characters", "Shorten the ontology name."));
        }
        if (draft.description() != null && draft.description().length() > 4000) {
            diagnostics.add(error("description_too_long", "/description", null,
                    "Ontology description exceeds 4000 characters", "Shorten the description."));
        }
        if (draft.namespaces().size() > MAX_NAMESPACES) {
            diagnostics.add(error("too_many_namespaces", "/namespaces", null,
                    "At most " + MAX_NAMESPACES + " namespaces are supported",
                    "Remove unused namespace declarations."));
        }
        Set<String> seen = new HashSet<>();
        for (int index = 0; index < draft.namespaces().size(); index++) {
            String namespace = draft.namespaces().get(index);
            String path = "/namespaces/" + index;
            if (!isAbsoluteUri(namespace)) {
                diagnostics.add(error("invalid_namespace", path, namespace,
                        "Namespace must be an absolute http, https, or urn URI",
                        "Use a valid absolute namespace IRI."));
            } else if (!seen.add(namespace)) {
                diagnostics.add(error("duplicate_namespace", path, namespace,
                        "Namespace is declared more than once", "Remove the duplicate declaration."));
            }
        }
    }

    private static void validateClasses(
            List<OntologyDraftClass> classes,
            Map<String, String> termPaths,
            Map<String, Integer> classIndexes,
            List<OntologyDraftDiagnostic> diagnostics) {
        if (classes.size() > MAX_CLASSES) {
            diagnostics.add(error("too_many_classes", "/classes", null,
                    "At most " + MAX_CLASSES + " classes are supported", "Split the ontology into modules."));
        }
        for (int index = 0; index < classes.size(); index++) {
            OntologyDraftClass entry = classes.get(index);
            String base = "/classes/" + index;
            if (entry == null) {
                diagnostics.add(error("invalid_class", base, null,
                        "Class entry must be an object", "Provide a class URI, label and metadata."));
                continue;
            }
            validateTermUri(entry.uri(), base + "/uri", entry.uri(), termPaths, diagnostics);
            if (isAbsoluteUri(entry.uri())) {
                classIndexes.putIfAbsent(entry.uri(), index);
            }
            validateLabelAliasesAnnotations(entry.label(), entry.aliases(), entry.annotations(),
                    base, entry.uri(), diagnostics);
            if (entry.superTypes().size() > MAX_SUPERTYPES) {
                diagnostics.add(error("too_many_supertypes", base + "/superTypes", entry.uri(),
                        "At most " + MAX_SUPERTYPES + " supertypes are supported",
                        "Reduce the direct supertype list."));
            }
            Set<String> seenSuperTypes = new HashSet<>();
            for (int superIndex = 0; superIndex < entry.superTypes().size(); superIndex++) {
                String superType = entry.superTypes().get(superIndex);
                String path = base + "/superTypes/" + superIndex;
                if (!isAbsoluteUri(superType)) {
                    diagnostics.add(error("invalid_supertype_uri", path, superType,
                            "Supertype must be an absolute URI", "Reference a declared class URI."));
                } else if (!seenSuperTypes.add(superType)) {
                    diagnostics.add(error("duplicate_supertype", path, superType,
                            "Supertype is declared more than once", "Remove the duplicate supertype."));
                }
            }
        }
    }

    private static void validateClassReferences(
            List<OntologyDraftClass> classes,
            Map<String, Integer> classIndexes,
            List<OntologyDraftDiagnostic> diagnostics) {
        for (int index = 0; index < classes.size(); index++) {
            OntologyDraftClass entry = classes.get(index);
            if (entry == null || !isAbsoluteUri(entry.uri())) {
                continue;
            }
            for (int superIndex = 0; superIndex < entry.superTypes().size(); superIndex++) {
                String superType = entry.superTypes().get(superIndex);
                if (isAbsoluteUri(superType) && !classIndexes.containsKey(superType)) {
                    diagnostics.add(error("unknown_supertype", "/classes/" + index + "/superTypes/" + superIndex,
                            superType, "Supertype is not declared in this draft",
                            "Declare the supertype class or remove the reference."));
                }
            }
        }
    }

    private static void validateProperties(
            List<OntologyDraftProperty> properties,
            Map<String, String> termPaths,
            Set<String> classUris,
            List<OntologyDraftDiagnostic> diagnostics) {
        if (properties.size() > MAX_PROPERTIES) {
            diagnostics.add(error("too_many_properties", "/properties", null,
                    "At most " + MAX_PROPERTIES + " properties are supported",
                    "Split the ontology into modules."));
        }
        for (int index = 0; index < properties.size(); index++) {
            OntologyDraftProperty entry = properties.get(index);
            String base = "/properties/" + index;
            if (entry == null) {
                diagnostics.add(error("invalid_property", base, null,
                        "Property entry must be an object", "Provide a property URI, label and metadata."));
                continue;
            }
            validateTermUri(entry.uri(), base + "/uri", entry.uri(), termPaths, diagnostics);
            validateLabelAliasesAnnotations(entry.label(), entry.aliases(), entry.annotations(),
                    base, entry.uri(), diagnostics);
            validateClassReference(entry.domain(), base + "/domain", entry.uri(), classUris,
                    "unknown_domain_class", diagnostics);
            validateClassReference(entry.range(), base + "/range", entry.uri(), classUris,
                    "unknown_range_class", diagnostics);
            if (!entry.constraints().isEmpty()
                    && (entry.domain() == null || entry.domain().isBlank())) {
                diagnostics.add(error("constraint_requires_domain", base + "/domain", entry.uri(),
                        "Constrained property must declare a domain class",
                        "Set domain to a declared class URI so constraints compile into a SHACL shape."));
            }
            validateConstraints(entry, base, diagnostics);
        }
    }

    private static void validateClassReference(
            String classUri, String path, String propertyUri, Set<String> classUris,
            String code, List<OntologyDraftDiagnostic> diagnostics) {
        if (classUri == null) {
            return;
        }
        if (classUri.isBlank()) {
            diagnostics.add(error("invalid_class_reference", path, propertyUri,
                    "Referenced class must be a non-blank absolute URI",
                    "Provide a declared class URI or null when unconstrained."));
        } else if (!isAbsoluteUri(classUri)) {
            diagnostics.add(error("invalid_class_reference", path, propertyUri,
                    "Referenced class must be an absolute URI", "Use a declared class URI."));
        } else if (!classUris.contains(classUri)) {
            diagnostics.add(error(code, path, propertyUri,
                    "Referenced class is not declared in this draft",
                    "Declare the class or correct the domain/range reference."));
        }
    }

    private static void validateConstraints(
            OntologyDraftProperty property, String base,
            List<OntologyDraftDiagnostic> diagnostics) {
        if (property.constraints().size() > MAX_CONSTRAINTS) {
            diagnostics.add(error("too_many_constraints", base + "/constraints", property.uri(),
                    "At most " + MAX_CONSTRAINTS + " constraints are supported",
                    "Remove unused constraints."));
        }
        Set<String> singletonTypes = new HashSet<>();
        Set<String> allowedValues = new HashSet<>();
        Long minCount = null;
        Long maxCount = null;
        for (int index = 0; index < property.constraints().size(); index++) {
            OntologyDraftConstraint constraint = property.constraints().get(index);
            String path = base + "/constraints/" + index;
            if (constraint == null || constraint.type() == null || constraint.type().isBlank()) {
                diagnostics.add(error("invalid_constraint", path, property.uri(),
                        "Constraint type is required", "Use a supported constraint type."));
                continue;
            }
            String type = constraint.type();
            String value = constraint.value();
            if (!SUPPORTED_CONSTRAINTS.contains(type)) {
                diagnostics.add(error("unsupported_constraint", path, property.uri(),
                        "Unsupported constraint type: " + type,
                        "Use datatype, minCount, maxCount, or allowedValue."));
                continue;
            }
            if (!"allowedValue".equals(type) && !singletonTypes.add(type)) {
                diagnostics.add(error("duplicate_constraint", path, property.uri(),
                        "Constraint type is specified more than once: " + type,
                        "Keep one " + type + " constraint."));
            }
            if (value == null || value.isBlank()) {
                diagnostics.add(error("invalid_constraint_value", path, property.uri(),
                        "Constraint value is required", "Provide a non-blank constraint value."));
                continue;
            }
            switch (type) {
                case "datatype" -> {
                    if (!SUPPORTED_DATATYPES.contains(value)) {
                        diagnostics.add(error("unsupported_datatype", path, value,
                                "Unsupported datatype: " + value,
                                "Use string, integer, boolean, decimal, dateTime, or anyURI."));
                    }
                }
                case "minCount", "maxCount" -> {
                    Long parsed = parseCount(value);
                    if (parsed == null) {
                        diagnostics.add(error("invalid_constraint_value", path, property.uri(),
                                type + " must be a non-negative integer", "Use an integer between 0 and 100000."));
                    } else if ("minCount".equals(type)) {
                        minCount = parsed;
                    } else {
                        maxCount = parsed;
                    }
                }
                case "allowedValue" -> {
                    if (value.length() > 500) {
                        diagnostics.add(error("constraint_value_too_long", path, property.uri(),
                                "allowedValue exceeds 500 characters", "Shorten the allowed value."));
                    } else if (!allowedValues.add(value)) {
                        diagnostics.add(error("duplicate_constraint_value", path, value,
                                "allowedValue is repeated", "Remove the duplicate value."));
                    }
                }
                default -> throw new IllegalStateException("Unhandled supported constraint: " + type);
            }
        }
        if (minCount != null && maxCount != null && minCount > maxCount) {
            diagnostics.add(error("invalid_constraint_range", base + "/constraints", property.uri(),
                    "minCount cannot exceed maxCount", "Correct the cardinality constraints."));
        }
    }

    private static Long parseCount(String value) {
        try {
            long parsed = Long.parseLong(value);
            return parsed >= 0 && parsed <= 100_000 ? parsed : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static void validateTermUri(
            String uri, String path, String term, Map<String, String> termPaths,
            List<OntologyDraftDiagnostic> diagnostics) {
        if (!isAbsoluteUri(uri)) {
            diagnostics.add(error("invalid_term_uri", path, term,
                    "Term URI must be an absolute http, https, or urn URI",
                    "Provide a stable absolute IRI."));
            return;
        }
        String existing = termPaths.putIfAbsent(uri, path);
        if (existing != null) {
            diagnostics.add(error("duplicate_term_uri", path, uri,
                    "Term URI is declared more than once",
                    "Use a unique URI; existing declaration is at " + existing + "."));
        }
    }

    private static void validateLabelAliasesAnnotations(
            String label, List<String> aliases, Map<String, String> annotations,
            String base, String term, List<OntologyDraftDiagnostic> diagnostics) {
        if (label == null || label.isBlank()) {
            diagnostics.add(error("label_required", base + "/label", term,
                    "Term label is required", "Provide a non-blank label."));
        } else if (label.length() > 255) {
            diagnostics.add(error("label_too_long", base + "/label", term,
                    "Term label exceeds 255 characters", "Shorten the label."));
        }
        if (aliases.size() > MAX_ALIASES) {
            diagnostics.add(error("too_many_aliases", base + "/aliases", term,
                    "At most " + MAX_ALIASES + " aliases are supported", "Remove unused aliases."));
        }
        Set<String> seenAliases = new HashSet<>();
        for (int index = 0; index < aliases.size(); index++) {
            String alias = aliases.get(index);
            String path = base + "/aliases/" + index;
            if (alias == null || alias.isBlank()) {
                diagnostics.add(error("invalid_alias", path, term,
                        "Alias must be non-blank", "Provide a non-blank alias."));
            } else if (alias.length() > 255) {
                diagnostics.add(error("alias_too_long", path, term,
                        "Alias exceeds 255 characters", "Shorten the alias."));
            } else if (!seenAliases.add(alias.toLowerCase(Locale.ROOT))) {
                diagnostics.add(error("duplicate_alias", path, term,
                        "Alias is repeated for this term", "Remove the duplicate alias."));
            }
        }
        if (annotations.size() > MAX_ANNOTATIONS) {
            diagnostics.add(error("too_many_annotations", base + "/annotations", term,
                    "At most " + MAX_ANNOTATIONS + " annotations are supported",
                    "Remove unused annotations."));
        }
        for (Map.Entry<String, String> annotation : annotations.entrySet()) {
            String key = annotation.getKey();
            String value = annotation.getValue();
            String path = base + "/annotations/" + (key == null ? "null" : key);
            if (key == null || key.isBlank() || key.length() > 128) {
                diagnostics.add(error("invalid_annotation_key", path, term,
                        "Annotation key must be non-blank and at most 128 characters",
                        "Use a short non-blank annotation key."));
            }
            if (value == null || value.isBlank() || value.length() > 1000) {
                diagnostics.add(error("invalid_annotation_value", path, term,
                        "Annotation value must be non-blank and at most 1000 characters",
                        "Provide a non-blank value of at most 1000 characters."));
            }
        }
    }

    private static void validateInheritanceCycles(
            List<OntologyDraftClass> classes, Map<String, Integer> classIndexes,
            List<OntologyDraftDiagnostic> diagnostics) {
        Map<String, List<String>> superTypes = new HashMap<>();
        for (OntologyDraftClass entry : classes) {
            if (entry != null && isAbsoluteUri(entry.uri())) {
                superTypes.put(entry.uri(), entry.superTypes().stream()
                        .filter(OntologyDraftValidator::isAbsoluteUri).toList());
            }
        }
        for (String uri : classIndexes.keySet()) {
            if (hasCycle(uri, superTypes, new HashSet<>(), new HashSet<>())) {
                Integer index = classIndexes.get(uri);
                diagnostics.add(error("class_cycle", "/classes/" + index + "/superTypes", uri,
                        "Class inheritance contains a cycle",
                        "Remove the cyclic supertype relationship."));
            }
        }
    }

    private static boolean hasCycle(
            String uri, Map<String, List<String>> superTypes, Set<String> visiting,
            Set<String> visited) {
        if (visiting.contains(uri)) {
            return true;
        }
        if (visited.contains(uri)) {
            return false;
        }
        visiting.add(uri);
        boolean cycle = false;
        for (String parent : superTypes.getOrDefault(uri, List.of())) {
            if (hasCycle(parent, superTypes, visiting, visited)) {
                cycle = true;
            }
        }
        visiting.remove(uri);
        visited.add(uri);
        return cycle;
    }

    private static boolean isAbsoluteUri(String value) {
        if (value == null || value.isBlank() || value.chars().anyMatch(Character::isWhitespace)) {
            return false;
        }
        try {
            URI uri = URI.create(value);
            return uri.isAbsolute() && uri.getScheme() != null
                    && URI_SCHEMES.contains(uri.getScheme().toLowerCase(Locale.ROOT))
                    && !uri.getSchemeSpecificPart().isBlank();
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static OntologyDraftDiagnostic error(
            String code, String path, String term, String message, String remediation) {
        return new OntologyDraftDiagnostic(code, path, term, message, remediation);
    }
}
