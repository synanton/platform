package org.synanton.synflux.experiment;

/** Typed mention candidate plus optional upstream source evidence. */
public record TypedMentionCandidate(
        String mentionId,
        String surfaceForm,
        String proposedType,
        String sourceContentRefId,
        String sourceVersionId,
        Integer chunkOrdinal,
        Integer charStart,
        Integer charEnd,
        String context,
        String extractionGeneration
) {
    public TypedMentionCandidate(String mentionId, String surfaceForm, String proposedType) {
        this(mentionId, surfaceForm, proposedType, null, null, null, null, null, null, null);
    }

    public boolean hasCompleteSourceEvidence() {
        return !blank(sourceContentRefId)
                && !blank(sourceVersionId)
                && chunkOrdinal != null && chunkOrdinal >= 0
                && charStart != null && charStart >= 0
                && charEnd != null && charEnd > charStart
                && !blank(context)
                && !blank(extractionGeneration);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
