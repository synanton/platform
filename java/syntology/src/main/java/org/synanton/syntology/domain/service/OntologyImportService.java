package org.synanton.syntology.domain.service;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.synanton.syntology.domain.model.OntologyVersion;
import org.synanton.syntology.domain.model.ontology.OntologyDraft;
import org.synanton.syntology.domain.model.ontology.OntologyDraftDiagnostic;
import org.synanton.syntology.domain.model.ontology.OntologyImportResult;
import org.synanton.syntology.domain.model.ontology.ParsedOntologyImport;
import org.synanton.syntology.domain.port.out.MetadataRepository;
import org.synanton.syntology.domain.port.out.OntologyDraftRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Import artifacts into owner-scoped drafts only; immutable releases are never changed. */
@Service
public class OntologyImportService {
    public static final int MAX_IMPORT_BYTES = 2 * 1024 * 1024;

    private final OntologyDraftRepository draftRepository;
    private final MetadataRepository metadataRepository;
    private final ProjectAuthorizationService authorizationService;
    private final OntologyDraftValidator draftValidator;
    private final OntologyArtifactParser parser;
    private final Clock clock;

    public OntologyImportService(
            OntologyDraftRepository draftRepository,
            MetadataRepository metadataRepository,
            ProjectAuthorizationService authorizationService,
            OntologyDraftValidator draftValidator,
            OntologyArtifactParser parser,
            Clock clock
    ) {
        this.draftRepository = draftRepository;
        this.metadataRepository = metadataRepository;
        this.authorizationService = authorizationService;
        this.draftValidator = draftValidator;
        this.parser = parser;
        this.clock = clock;
    }

    @Transactional
    public OntologyImportResult importDraft(
            String ontologyId,
            String format,
            String filename,
            String entry,
            Long expectedRevision,
            byte[] content
    ) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        if (!OntologyDraftValidator.isValidOntologyId(ontologyId)) {
            throw new IllegalArgumentException(
                    "ontologyId must be a URI-safe identifier of at most 64 characters");
        }
        if (expectedRevision != null && expectedRevision < 1) {
            throw new IllegalArgumentException("expectedRevision must be at least 1");
        }
        byte[] bytes = content == null ? new byte[0] : content;
        if (bytes.length > MAX_IMPORT_BYTES) {
            throw new OntologyImportException(List.of(new OntologyDraftDiagnostic(
                    "import_too_large", "/file", filename == null ? null : filename,
                    "Import exceeds the " + MAX_IMPORT_BYTES + " byte limit",
                    "Reduce the artifact size or split the ontology into modules.")));
        }

        OntologyDraft existing = draftRepository.findDraftForUpdate(actor.tenantId(), ontologyId)
                .map(found -> {
                    if (!found.ownerActorId().equals(actor.actorId())) {
                        throw new OntologyDraftNotFoundException(ontologyId);
                    }
                    return found;
                })
                .orElse(null);
        OntologyVersion releaseFallback = null;
        if (existing != null) {
            if (expectedRevision == null) {
                throw new OntologyAuthoringConflictException(
                        "expectedRevision is required when importing into an existing draft");
            }
            if (existing.revision() != expectedRevision) {
                throw new OntologyAuthoringConflictException(
                        "Expected draft revision " + expectedRevision + " but current revision is "
                                + existing.revision());
            }
        } else {
            List<OntologyVersion> releases = metadataRepository.findAll(actor.tenantId()).stream()
                    .filter(version -> ontologyId.equals(version.ontologyId()))
                    .toList();
            if (releases.isEmpty()) {
                throw new OntologyDraftNotFoundException(ontologyId);
            }
            if (expectedRevision != null) {
                throw new OntologyAuthoringConflictException(
                        "Ontology draft does not exist at expected revision " + expectedRevision);
            }
            releaseFallback = releases.stream()
                    .filter(version -> "ACTIVE".equals(version.status()))
                    .max(Comparator.comparing(OntologyVersion::createdAt)
                            .thenComparing(version -> value(version.releaseId())))
                    .orElseGet(() -> releases.stream()
                            .max(Comparator.comparing(OntologyVersion::createdAt)
                                    .thenComparing(version -> value(version.releaseId())))
                            .orElseThrow());
        }

        ParsedOntologyImport parsed = parser.parse(format, bytes, filename, entry);
        String name = firstNonBlank(parsed.name(),
                existing != null ? existing.name() : releaseFallback != null
                        ? firstNonBlank(releaseFallback.label(), ontologyId) : ontologyId);
        String description = firstNonBlank(parsed.description(),
                existing != null ? existing.description() : releaseFallback != null
                        ? releaseFallback.description() : "");
        Instant now = clock.instant();
        OntologyDraft candidate = new OntologyDraft(
                actor.tenantId(),
                ontologyId,
                actor.actorId(),
                existing == null ? 1 : existing.revision() + 1,
                name,
                description,
                parsed.namespaces(),
                parsed.classes(),
                parsed.properties(),
                existing == null ? actor.actorId() : existing.createdBy(),
                actor.actorId(),
                existing == null ? now : existing.createdAt(),
                now);
        List<OntologyDraftDiagnostic> diagnostics = draftValidator.validate(candidate);
        if (!diagnostics.isEmpty()) {
            throw new OntologyImportException(OntologyDraftDiagnostic.sorted(diagnostics));
        }
        boolean written;
        if (existing == null) {
            written = draftRepository.insertDraft(candidate);
        } else {
            written = draftRepository.updateDraft(actor.tenantId(), ontologyId, actor.actorId(),
                    existing.revision(), candidate);
        }
        if (!written) {
            var concurrent = draftRepository.findDraft(actor.tenantId(), ontologyId);
            if (concurrent.isPresent()
                    && !concurrent.get().ownerActorId().equals(actor.actorId())) {
                throw new OntologyDraftNotFoundException(ontologyId);
            }
            throw new OntologyAuthoringConflictException("Ontology draft changed concurrently");
        }
        OntologyDraft persisted = draftRepository.findDraft(actor.tenantId(), ontologyId)
                .orElseThrow(() -> new DataAccessResourceFailureException(
                        "Persisted ontology draft could not be read"));
        return new OntologyImportResult(
                format.trim().toLowerCase(Locale.ROOT), OntologyDigest.sha256(bytes), persisted);
    }

    private static String firstNonBlank(String preferred, String fallback) {
        return preferred != null && !preferred.isBlank() ? preferred : fallback;
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }
}
