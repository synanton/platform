package org.synanton.syntology.domain.service;

/** Authorized project release exists, but the requested ontology module is not contained in it. */
public class ProjectReleaseModuleNotFoundException extends ProjectNotFoundException {
    private static final long serialVersionUID = 1L;

    public ProjectReleaseModuleNotFoundException(String message) {
        super(message);
    }
}
