package org.synanton.ingestioncache.compliance;

/** Raised when a compliance deletion cascade leaves one or more record types undeleted. */
public class ComplianceDeletionException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final transient ComplianceDeletionStore.DeletionResult result;

    public ComplianceDeletionException(String message,
                                       ComplianceDeletionStore.DeletionResult result) {
        super(message);
        this.result = result;
    }

    public ComplianceDeletionException(String message, Throwable cause,
                                       ComplianceDeletionStore.DeletionResult result) {
        super(message, cause);
        this.result = result;
    }

    public ComplianceDeletionStore.DeletionResult result() {
        return result;
    }
}
