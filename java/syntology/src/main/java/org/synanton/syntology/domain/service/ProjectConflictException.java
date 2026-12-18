package org.synanton.syntology.domain.service;

/** Optimistic revision or immutable-content conflict. */
public class ProjectConflictException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public ProjectConflictException(String message) {
        super(message);
    }
}
