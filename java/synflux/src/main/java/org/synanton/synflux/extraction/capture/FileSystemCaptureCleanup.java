package org.synanton.synflux.extraction.capture;

import java.nio.file.Path;
import java.util.Objects;
import java.util.UUID;
import org.synanton.extraction.engine.capture.FileSystemCaptureStore;
import org.synanton.ingestioncache.compliance.CaptureCleanup;

/** Production capture cleanup adapter backed by the tenant-scoped filesystem capture store. */
public final class FileSystemCaptureCleanup implements CaptureCleanup {
    private final FileSystemCaptureStore store;

    public FileSystemCaptureCleanup(Path root) {
        this.store = new FileSystemCaptureStore(Objects.requireNonNull(root, "root"));
    }

    @Override
    public Result deleteCapture(String tenantId, UUID sourceVersionId) {
        var deletion = store.deleteSource(tenantId, sourceVersionId.toString());
        return new Result(deletion.diagnosticArtifactsDeleted(),
            deletion.captureDirectoryRemoved());
    }
}
