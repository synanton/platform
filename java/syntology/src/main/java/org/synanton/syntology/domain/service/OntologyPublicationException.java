package org.synanton.syntology.domain.service;

/** Structured, fail-closed ontology draft publication or export failure. */
public final class OntologyPublicationException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final int status;
    private final String code;

    public OntologyPublicationException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public OntologyPublicationException(int status, String code, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.code = code;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }
}
