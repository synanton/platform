package org.synanton.syntology.domain.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/** Deterministic UUIDv5 identities for authoritative project evidence. */
final class ProjectIdentity {
    private static final UUID SYNANTON_NAMESPACE = UUID.fromString("6d7f0b68-004d-4a9b-90d3-9f1f54d529f3");

    private ProjectIdentity() {
    }

    static UUID validationRunId(
            String tenantId,
            String projectId,
            long projectRevision,
            String manifestDigest,
            String validatorVersion,
            String rulesetVersion,
            String inputFingerprint,
            String resultDigest
    ) {
        return uuidV5("project-validation-v1", tenantId, projectId, Long.toString(projectRevision),
                manifestDigest, validatorVersion, rulesetVersion, inputFingerprint, resultDigest);
    }

    static UUID ontologyDraftValidationRunId(
            String tenantId,
            String ontologyId,
            long draftRevision,
            String contentDigest,
            String validatorVersion,
            String rulesetVersion
    ) {
        return uuidV5("ontology-draft-validation-v1", tenantId, ontologyId,
                Long.toString(draftRevision), contentDigest, validatorVersion, rulesetVersion);
    }

    static UUID ontologyDraftReleaseId(
            String tenantId,
            String ontologyId,
            String contentDigest,
            String releaseDigest
    ) {
        return uuidV5("ontology-draft-release-v1", tenantId, ontologyId,
                contentDigest, releaseDigest);
    }

    static UUID ontologyBindingId(
            String tenantId,
            String scopeType,
            String scopeKey
    ) {
        return uuidV5("ontology-binding-v1", tenantId, scopeType, scopeKey);
    }

    static UUID ontologyBindingAuditEventId(
            String tenantId,
            String bindingId,
            long revision,
            String operation
    ) {
        return uuidV5("ontology-binding-audit-v1", tenantId, bindingId,
                Long.toString(revision), operation);
    }

    static UUID projectReleaseId(
            String tenantId,
            String projectId,
            long projectRevision,
            String manifestDigest
    ) {
        return uuidV5("project-release-v1", tenantId, projectId, Long.toString(projectRevision), manifestDigest);
    }

    private static UUID uuidV5(String kind, String... parts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            digest.update(ByteBuffer.allocate(16)
                    .putLong(SYNANTON_NAMESPACE.getMostSignificantBits())
                    .putLong(SYNANTON_NAMESPACE.getLeastSignificantBits())
                    .array());
            digest.update(kind.getBytes(StandardCharsets.UTF_8));
            for (String part : parts) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
                digest.update(bytes);
            }
            byte[] uuid = new byte[16];
            System.arraycopy(digest.digest(), 0, uuid, 0, uuid.length);
            uuid[6] = (byte) ((uuid[6] & 0x0f) | 0x50);
            uuid[8] = (byte) ((uuid[8] & 0x3f) | 0x80);
            ByteBuffer buffer = ByteBuffer.wrap(uuid);
            return new UUID(buffer.getLong(), buffer.getLong());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-1 is unavailable for UUIDv5", ex);
        }
    }
}
