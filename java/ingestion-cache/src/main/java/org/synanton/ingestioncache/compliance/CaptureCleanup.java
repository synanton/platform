package org.synanton.ingestioncache.compliance;

import java.util.UUID;

/** Phase 2b hook for capture directory and retained diagnostic artifact cleanup. */
@FunctionalInterface
public interface CaptureCleanup {

    record Result(int diagnosticArtifactsDeleted, boolean captureDirectoryRemoved) {
        public Result {
            if (diagnosticArtifactsDeleted < 0) {
                throw new IllegalArgumentException("diagnosticArtifactsDeleted must be >= 0");
            }
        }
    }

    Result deleteCapture(String tenantId, UUID sourceVersionId);
}
