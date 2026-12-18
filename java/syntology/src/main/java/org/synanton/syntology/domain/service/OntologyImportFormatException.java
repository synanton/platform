package org.synanton.syntology.domain.service;

import java.util.List;

/** Explicit unsupported import-format failure. */
public class OntologyImportFormatException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final String requestedFormat;
    private final transient List<String> supportedFormats;

    public OntologyImportFormatException(String requestedFormat, List<String> supportedFormats) {
        super("Unsupported ontology import format: " + requestedFormat);
        this.requestedFormat = requestedFormat;
        this.supportedFormats = List.copyOf(supportedFormats);
    }

    public String requestedFormat() {
        return requestedFormat;
    }

    public List<String> supportedFormats() {
        return supportedFormats;
    }
}
