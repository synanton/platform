package org.synanton.syntology.domain.model.schema;

import java.util.List;

public record PropertyConstraint(
        String pathIri,
        String datatypeIri,
        Integer minCount,
        Integer maxCount,
        List<String> allowedValues
) {
    public PropertyConstraint {
        allowedValues = allowedValues == null ? List.of() : List.copyOf(allowedValues);
    }

    public PropertyConstraint(String pathIri, String datatypeIri, Integer minCount, Integer maxCount) {
        this(pathIri, datatypeIri, minCount, maxCount, List.of());
    }
}
