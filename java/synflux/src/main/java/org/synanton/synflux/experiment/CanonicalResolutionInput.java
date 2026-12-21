package org.synanton.synflux.experiment;

import org.synanton.synflux.extraction.ontology.OntologyRelease;
import org.synanton.synflux.resolution.CanonicalCatalog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Input to the canonical-resolution stage: binding, pinned catalog and typed candidates. */
public record CanonicalResolutionInput(
        String tenantId,
        OntologyRelease binding,
        CanonicalCatalog catalog,
        CanonicalCatalogPin catalogPin,
        List<TypedMentionCandidate> candidates,
        String upstreamMentionExtractionStatus,
        String upstreamMentionExtractionDiagnostic
) {
    public CanonicalResolutionInput {
        candidates = candidates == null
                ? null
                : Collections.unmodifiableList(new ArrayList<>(candidates));
    }

    public CanonicalResolutionInput(
            String tenantId,
            OntologyRelease binding,
            CanonicalCatalog catalog,
            CanonicalCatalogPin catalogPin,
            List<TypedMentionCandidate> candidates
    ) {
        this(tenantId, binding, catalog, catalogPin, candidates,
                CanonicalResolutionStage.UPSTREAM_MENTION_EXTRACTION_STATUS,
                CanonicalResolutionStage.SYNTHETIC_INPUT_DIAGNOSTIC);
    }
}
