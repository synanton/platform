package org.synanton.syntology.domain.model.ontology;

import java.util.List;

/** Stable fail-closed resolution error carrying ordered redacted candidate diagnostics. */
@SuppressWarnings("serial")
public final class OntologyBindingResolutionException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final String code;
    private final String contractVersion;
    private final List<OntologyBindingResolutionCandidate> diagnostics;

    public OntologyBindingResolutionException(
            String code,
            String message,
            String contractVersion,
            List<OntologyBindingResolutionCandidate> diagnostics
    ) {
        super(message);
        this.code = code;
        this.contractVersion = contractVersion;
        this.diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
    }

    public String code() {
        return code;
    }

    public String contractVersion() {
        return contractVersion;
    }

    public List<OntologyBindingResolutionCandidate> diagnostics() {
        return diagnostics;
    }
}
