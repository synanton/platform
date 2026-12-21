package org.synanton.synflux.experiment;

/** Explicit per-candidate outcome recorded by the canonical-resolution Factory stage. */
public enum CanonicalResolutionOutcome {
    RESOLVED,
    UNRESOLVED,
    AMBIGUOUS,
    REJECTED
}
