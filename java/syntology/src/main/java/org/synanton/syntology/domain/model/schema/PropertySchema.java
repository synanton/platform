package org.synanton.syntology.domain.model.schema;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

public record PropertySchema(
        String name,
        String path,
        String datatype,
        Integer minCount,
        Integer maxCount,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> allowedValues
) {
    public PropertySchema {
        allowedValues = allowedValues == null ? List.of() : List.copyOf(allowedValues);
    }

    public PropertySchema(String name, String path, String datatype, Integer minCount, Integer maxCount) {
        this(name, path, datatype, minCount, maxCount, List.of());
    }
}
