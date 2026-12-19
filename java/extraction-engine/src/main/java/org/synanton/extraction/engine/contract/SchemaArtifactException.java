package org.synanton.extraction.engine.contract;

/** Structured fail-closed error for loading or verifying an extraction schema artifact. */
public final class SchemaArtifactException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final String code;
    private final String field;

    public SchemaArtifactException(String code, String message, String field) {
        super(message);
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("code must not be blank");
        }
        this.code = code;
        this.field = field;
    }

    public String code() {
        return code;
    }

    public String field() {
        return field;
    }
}
