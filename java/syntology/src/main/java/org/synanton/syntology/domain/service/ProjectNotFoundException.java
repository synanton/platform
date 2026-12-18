package org.synanton.syntology.domain.service;

/** Requested project/revision/artifact is absent or not visible to the caller. */
public class ProjectNotFoundException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public ProjectNotFoundException(String message) {
        super(message);
    }
}
