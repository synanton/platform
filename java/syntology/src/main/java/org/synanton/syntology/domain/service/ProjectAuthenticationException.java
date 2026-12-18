package org.synanton.syntology.domain.service;

/** No verified actor context is available for an authoritative project operation. */
public class ProjectAuthenticationException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public ProjectAuthenticationException(String message) {
        super(message);
    }
}
