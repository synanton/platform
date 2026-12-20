package org.synanton.synflux.experiment;

/** Explicit stage/run outcome vocabulary preserved by the Factory manifest. */
public enum ExperimentOutcome {
    SUCCEEDED,
    PARTIAL,
    ABSTAINED,
    REJECTED,
    SKIPPED,
    FAILED,
    CANCELLED
}
