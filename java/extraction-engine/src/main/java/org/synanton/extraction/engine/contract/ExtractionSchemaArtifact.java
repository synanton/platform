package org.synanton.extraction.engine.contract;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Verified immutable extraction schema artifact loaded through the #827 adapter seam. */
public record ExtractionSchemaArtifact(
    String schemaFormatVersion,
    String compilerVersion,
    String ontologyId,
    String releaseId,
    String releaseDigest,
    String irDigest,
    String schemaDigest,
    Set<String> entityTypes,
    Map<String, PropertyDefinition> properties,
    JsonNode lineSchema
) {
    public ExtractionSchemaArtifact {
        Objects.requireNonNull(entityTypes, "entityTypes");
        Objects.requireNonNull(properties, "properties");
        Objects.requireNonNull(lineSchema, "lineSchema");
        entityTypes = Set.copyOf(entityTypes);
        properties = Map.copyOf(properties);
    }

    public record PropertyDefinition(
        String id,
        String kind,
        List<String> domain,
        String range,
        String inverseOf
    ) {
        public PropertyDefinition {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(kind, "kind");
            domain = List.copyOf(domain);
        }
    }

    public String predicateIds() {
        return String.join(", ", properties.values().stream()
            .filter(property -> "object".equals(property.kind()))
            .map(PropertyDefinition::id)
            .sorted()
            .toList());
    }

    public String allowedTypes() {
        return String.join(", ", entityTypes.stream().sorted().toList());
    }

    public boolean allowsEntityType(String type) {
        return type != null && entityTypes.contains(type);
    }

    public boolean allowsRelation(String subjectType, String predicate, String objectType) {
        PropertyDefinition definition = properties.get(predicate);
        if (definition == null || !"object".equals(definition.kind())) {
            return false;
        }
        return definition.domain().contains(subjectType) && definition.range().equals(objectType);
    }
}
