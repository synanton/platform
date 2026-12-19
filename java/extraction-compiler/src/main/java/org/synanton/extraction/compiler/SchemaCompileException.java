package org.synanton.extraction.compiler;

import com.fasterxml.jackson.databind.node.ObjectNode;

/** Structured fail-closed error for schema compilation and artifact consumption. */
public final class SchemaCompileException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final String code;
    private final String field;
    private final String expected;
    private final String actual;

    public SchemaCompileException(String code, String message, String field) {
        this(code, message, field, null, null);
    }

    public SchemaCompileException(String code, String message, String field,
                                  String expected, String actual) {
        super(message);
        this.code = require(code, "code");
        this.field = field;
        this.expected = expected;
        this.actual = actual;
    }

    public String code() {
        return code;
    }

    public String field() {
        return field;
    }

    public String expected() {
        return expected;
    }

    public String actual() {
        return actual;
    }

    public ObjectNode toJson() {
        ObjectNode value = CanonicalJson.object();
        value.put("code", code);
        value.put("message", getMessage());
        if (field != null && !field.isBlank()) {
            value.put("field", field);
        }
        if (expected != null) {
            value.put("expected", expected);
        }
        if (actual != null) {
            value.put("actual", actual);
        }
        return value;
    }

    private static String require(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
