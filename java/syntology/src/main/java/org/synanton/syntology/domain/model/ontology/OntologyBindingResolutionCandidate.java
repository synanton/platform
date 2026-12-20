package org.synanton.syntology.domain.model.ontology;

/** One ordered candidate decision entry; redacted entries carry no resource identity or digest. */
public record OntologyBindingResolutionCandidate(
        String slot,
        OntologyBindingResolutionSource source,
        OntologyBindingResolutionCandidateOutcome outcome,
        String visibility,
        String code,
        String message,
        OntologyBindingScopeType scopeType,
        String scopeKey,
        String bindingId,
        Long bindingRevision,
        String projectReleaseId,
        String projectReleaseDigest,
        String ontologyId,
        String ontologyReleaseId,
        String ontologyReleaseDigest
) {
    public static final String VISIBILITY_VISIBLE = "VISIBLE";
    public static final String VISIBILITY_REDACTED = "REDACTED";
    public static final String REDACTED_CODE = "CANDIDATE_UNAVAILABLE";

    public static OntologyBindingResolutionCandidate notConfigured(
            String slot, OntologyBindingResolutionSource source) {
        return new OntologyBindingResolutionCandidate(
                slot, source, OntologyBindingResolutionCandidateOutcome.NOT_CONFIGURED,
                VISIBILITY_VISIBLE, null, "No candidate configured at this precedence slot",
                null, null, null, null, null, null, null, null, null);
    }

    public static OntologyBindingResolutionCandidate redacted(
            String slot, OntologyBindingResolutionSource source,
            OntologyBindingResolutionCandidateOutcome outcome) {
        return new OntologyBindingResolutionCandidate(
                slot, source, outcome, VISIBILITY_REDACTED, REDACTED_CODE,
                "Candidate is unavailable", null, null, null, null, null, null, null, null, null);
    }

    public static OntologyBindingResolutionCandidate selected(
            String slot,
            OntologyBindingResolutionSource source,
            OntologyBindingScopeType scopeType,
            String scopeKey,
            String bindingId,
            Long bindingRevision,
            String projectReleaseId,
            String projectReleaseDigest,
            String ontologyId,
            String ontologyReleaseId,
            String ontologyReleaseDigest
    ) {
        return new OntologyBindingResolutionCandidate(
                slot, source, OntologyBindingResolutionCandidateOutcome.SELECTED,
                VISIBILITY_VISIBLE, null, null, scopeType, scopeKey, bindingId, bindingRevision,
                projectReleaseId, projectReleaseDigest, ontologyId, ontologyReleaseId,
                ontologyReleaseDigest);
    }

    public static OntologyBindingResolutionCandidate rejected(
            String slot,
            OntologyBindingResolutionSource source,
            String code,
            String message,
            OntologyBindingScopeType scopeType,
            String scopeKey,
            String bindingId,
            Long bindingRevision,
            String projectReleaseId,
            String projectReleaseDigest,
            String ontologyId,
            String ontologyReleaseId,
            String ontologyReleaseDigest
    ) {
        return new OntologyBindingResolutionCandidate(
                slot, source, OntologyBindingResolutionCandidateOutcome.REJECTED,
                VISIBILITY_VISIBLE, code, message, scopeType, scopeKey, bindingId, bindingRevision,
                projectReleaseId, projectReleaseDigest, ontologyId, ontologyReleaseId,
                ontologyReleaseDigest);
    }
}
