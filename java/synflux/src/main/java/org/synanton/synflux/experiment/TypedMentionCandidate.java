package org.synanton.synflux.experiment;

/** Typed mention candidate supplied to the canonical-resolution stage. */
public record TypedMentionCandidate(
        String mentionId,
        String surfaceForm,
        String proposedType
) {
}
