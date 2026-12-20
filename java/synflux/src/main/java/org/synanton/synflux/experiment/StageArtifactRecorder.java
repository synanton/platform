package org.synanton.synflux.experiment;

import org.synanton.contentcache.ContentIntegrityException;
import org.synanton.contentcache.ContentMetadata;
import org.synanton.contentcache.ContentReference;
import org.synanton.contentcache.ContentStore;
import org.synanton.contentcache.PutResult;

import java.util.Objects;

/**
 * Thin adapter over the existing ContentStore. It does not create another artifact store:
 * stage payloads are written/read through the injected ContentStore and verified by digest.
 */
public final class StageArtifactRecorder {

    private final ContentStore contentStore;
    private final String tenantId;
    private final String ownerId;

    public StageArtifactRecorder(ContentStore contentStore, String tenantId, String ownerId) {
        this.contentStore = Objects.requireNonNull(contentStore);
        this.tenantId = requireText(tenantId, "tenantId");
        this.ownerId = requireText(ownerId, "ownerId");
    }

    public ArtifactReference store(String mediaType, byte[] payload) {
        String type = requireText(mediaType, "mediaType");
        Objects.requireNonNull(payload, "payload");
        PutResult result = contentStore.put(tenantId, payload, ContentMetadata.of(type, ownerId));
        ContentReference reference = result.reference();
        String digest = ExperimentJson.sha256(payload);
        if (!tenantId.equals(reference.tenantId()) || !("sha256:" + digest).equals(reference.digest())) {
            throw new ContentIntegrityException("ContentStore returned a reference for different bytes");
        }
        byte[] verified = contentStore.get(reference);
        if (verified == null || !ExperimentJson.sha256(verified).equals(digest)) {
            throw new ContentIntegrityException("ContentStore artifact failed digest verification");
        }
        return new ArtifactReference(type, "sha256:" + digest, payload.length, reference.encode());
    }

    public byte[] read(ArtifactReference artifact) {
        Objects.requireNonNull(artifact, "artifact");
        ContentReference reference = ContentReference.parse(artifact.contentReference());
        if (!tenantId.equals(reference.tenantId())
                || !artifact.sha256().equals(reference.digest())) {
            throw new ContentIntegrityException("artifact reference is outside tenant or digest pin");
        }
        byte[] bytes = contentStore.get(reference);
        if (bytes == null || !("sha256:" + ExperimentJson.sha256(bytes)).equals(artifact.sha256())) {
            throw new ContentIntegrityException("stored artifact digest mismatch for " + artifact.contentReference());
        }
        return bytes;
    }

    private static String requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " must not be blank");
        }
        return value;
    }
}
