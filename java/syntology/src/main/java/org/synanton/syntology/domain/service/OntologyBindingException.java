package org.synanton.syntology.domain.service;

/** Stable fail-closed ontology binding configuration error. */
public final class OntologyBindingException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final String code;

    public OntologyBindingException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
