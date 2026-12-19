package org.synanton.syntology.domain.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.synanton.syntology.app.SyntologyProperties;
import org.synanton.syntology.domain.model.OntologyVersion;
import org.synanton.syntology.domain.model.ontology.OntologyDraft;
import org.synanton.syntology.domain.model.ontology.OntologyDraftPublication;
import org.synanton.syntology.domain.model.ontology.OntologyDraftSnapshot;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationOutcome;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationRun;
import org.synanton.syntology.domain.model.schema.OntologySchemaIr;
import org.synanton.syntology.domain.port.out.MetadataRepository;
import org.synanton.syntology.domain.port.out.OntologyAdapter;
import org.synanton.syntology.domain.port.out.OntologyDraftPublicationRepository;
import org.synanton.syntology.domain.port.out.OntologyDraftRepository;
import org.synanton.syntology.domain.port.out.OntologyDraftValidationRepository;
import org.synanton.syntology.infra.jena.ShaclRuntimeMapper;
import org.synanton.syntology.infra.jena.TboxRuntimeMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/** Publishes one validated immutable draft snapshot and exports its canonical content. */
@Service
public class OntologyDraftPublicationService {
    public static final String EXPORT_FORMAT_JSON = "json";
    public static final String RELEASE_DIGEST_FORMAT = "ontology-draft-json-v1";
    private static final Pattern RELEASE_VERSION = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,31}$");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final OntologyDraftRepository draftRepository;
    private final OntologyDraftValidationRepository validationRepository;
    private final OntologyDraftPublicationRepository publicationRepository;
    private final MetadataRepository metadataRepository;
    private final OntologyAdapter ontologyAdapter;
    private final ProjectAuthorizationService authorizationService;
    private final OntologyDraftValidationService validationService;
    private final ProjectManifestDigest manifestDigest;
    private final TboxRuntimeMapper tboxRuntimeMapper;
    private final ShaclRuntimeMapper shaclRuntimeMapper;
    private final SyntologyProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public OntologyDraftPublicationService(
            OntologyDraftRepository draftRepository,
            OntologyDraftValidationRepository validationRepository,
            OntologyDraftPublicationRepository publicationRepository,
            MetadataRepository metadataRepository,
            OntologyAdapter ontologyAdapter,
            ProjectAuthorizationService authorizationService,
            OntologyDraftValidationService validationService,
            ProjectManifestDigest manifestDigest,
            TboxRuntimeMapper tboxRuntimeMapper,
            ShaclRuntimeMapper shaclRuntimeMapper,
            SyntologyProperties properties,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.draftRepository = draftRepository;
        this.validationRepository = validationRepository;
        this.publicationRepository = publicationRepository;
        this.metadataRepository = metadataRepository;
        this.ontologyAdapter = ontologyAdapter;
        this.authorizationService = authorizationService;
        this.validationService = validationService;
        this.manifestDigest = manifestDigest;
        this.tboxRuntimeMapper = tboxRuntimeMapper;
        this.shaclRuntimeMapper = shaclRuntimeMapper;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public ReleaseView publishDraft(
            String ontologyId,
            Long draftRevision,
            String validationRunId,
            String version,
            String label,
            String description
    ) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        if (!OntologyDraftValidator.isValidOntologyId(ontologyId)) {
            throw new IllegalArgumentException(
                    "ontologyId must be a URI-safe identifier of at most 64 characters");
        }
        if (draftRevision == null || draftRevision < 1) {
            throw new IllegalArgumentException("draftRevision is required and must be at least 1");
        }
        if (validationRunId == null || validationRunId.isBlank()) {
            throw new IllegalArgumentException("validationRunId is required");
        }
        String releaseVersion = requireVersion(version);
        OntologyDraft draft = draftRepository.findDraftForUpdate(actor.tenantId(), ontologyId)
                .filter(found -> found.ownerActorId().equals(actor.actorId()))
                .orElseThrow(() -> new OntologyDraftNotFoundException(ontologyId));
        if (draft.revision() != draftRevision) {
            throw new OntologyAuthoringConflictException(
                    "Draft revision " + draftRevision + " is not current; current revision is "
                            + draft.revision());
        }
        OntologyDraftValidationRun run = validationRepository.findById(
                        actor.tenantId(), validationRunId)
                .filter(found -> found.ontologyId().equals(ontologyId))
                .filter(found -> found.draftOwnerActorId().equals(actor.actorId()))
                .orElseThrow(() -> new OntologyDraftValidationRunNotFoundException(validationRunId));
        OntologyDraftSnapshot current = snapshot(draft);
        String currentDigest = validationService.contentDigest(current);
        if (run.draftRevision() != draftRevision
                || !run.contentDigest().equals(currentDigest)
                || !current.equals(run.snapshot())) {
            throw new OntologyAuthoringConflictException(
                    "Validation run does not evidence the exact current draft snapshot");
        }
        if (run.outcome() != OntologyDraftValidationOutcome.SUCCEEDED
                || run.resultDigest() == null
                || run.resultDigest().isBlank()
                || !run.diagnostics().isEmpty()) {
            throw new OntologyPublicationException(409, "ONTOLOGY_DRAFT_VALIDATION_REQUIRED",
                    "Draft revision " + draftRevision + " has no successful validation evidence");
        }
        String computedResultDigest = validationService.resultDigest(
                run, run.outcome(), run.diagnostics());
        if (!computedResultDigest.equals(run.resultDigest())) {
            throw new OntologyPublicationException(409, "ONTOLOGY_DRAFT_VALIDATION_REQUIRED",
                    "Validation result digest does not match the stored evidence");
        }

        OntologyDraftSnapshot snapshot = run.snapshot();
        String canonicalSnapshot = canonicalSnapshot(snapshot);
        String contentDigest = validationService.contentDigest(snapshot);
        String releaseDigest = releaseDigest(canonicalSnapshot);
        String releaseId = ProjectIdentity.ontologyDraftReleaseId(
                actor.tenantId(), ontologyId, contentDigest, releaseDigest).toString();
        Optional<OntologyDraftPublication> existingPublication =
                publicationRepository.findByReleaseId(actor.tenantId(), releaseId);
        if (existingPublication.isPresent()) {
            OntologyDraftPublication existing = existingPublication.get();
            if (!existing.ontologyId().equals(ontologyId)
                    || !existing.version().equals(releaseVersion)
                    || !existing.contentDigest().equals(contentDigest)
                    || !existing.releaseDigest().equals(releaseDigest)) {
                throw new OntologyPublicationException(409,
                        "ONTOLOGY_RELEASE_IDENTITY_CONFLICT",
                        "Exact snapshot is already published under a conflicting release identity");
            }
            OntologyVersion stored = metadataRepository.findByReleaseId(
                            actor.tenantId(), releaseId)
                    .orElseThrow(() -> new IllegalStateException(
                            "Published ontology release metadata is missing: " + releaseId));
            if (!stored.releaseDigest().equals(releaseDigest)
                    || !stored.version().equals(releaseVersion)
                    || !"PUBLISHED".equals(stored.status())) {
                throw new IllegalStateException(
                        "Published ontology release metadata conflicts with publication evidence: "
                                + releaseId);
            }
            return view(existing, stored);
        }
        Optional<OntologyVersion> existingVersion =
                metadataRepository.findByVersion(actor.tenantId(), releaseVersion);
        if (existingVersion.isPresent()) {
            throw new OntologyPublicationException(409, "ONTOLOGY_RELEASE_VERSION_CONFLICT",
                    "Ontology release version is already in use: " + releaseVersion);
        }
        String resolvedLabel = label == null || label.isBlank() ? snapshot.name() : label;
        if (resolvedLabel == null || resolvedLabel.isBlank() || resolvedLabel.length() > 255) {
            throw new IllegalArgumentException("label must be non-blank and at most 255 characters");
        }
        String resolvedDescription = description == null ? snapshot.description() : description;
        if (resolvedDescription == null) {
            resolvedDescription = "";
        }
        if (resolvedDescription.length() > 4000) {
            throw new IllegalArgumentException("description must be at most 4000 characters");
        }
        Instant now = clock.instant();
        String graphUri = properties.storage().jena().path() + "/" + actor.tenantId()
                + "/" + releaseVersion;
        OntologyVersion ontologyVersion = new OntologyVersion(
                UUID.fromString(releaseId), actor.tenantId(), releaseVersion, resolvedLabel,
                resolvedDescription, graphUri, "PUBLISHED", now, releaseId, releaseDigest,
                ontologyId);
        OntologyDraftPublication publication = new OntologyDraftPublication(
                actor.tenantId(), releaseId, ontologyId, releaseVersion, draftRevision,
                actor.actorId(), contentDigest, releaseDigest, snapshot, validationRunId,
                run.validatorVersion(), run.rulesetVersion(), run.resultDigest(),
                actor.actorId(), now);

        try {
            metadataRepository.insert(ontologyVersion);
        } catch (DataIntegrityViolationException conflict) {
            throw new OntologyPublicationException(409, "ONTOLOGY_RELEASE_VERSION_CONFLICT",
                    "Ontology release version is already in use: " + releaseVersion);
        }
        if (!publicationRepository.insert(publication)) {
            throw new OntologyPublicationException(409, "ONTOLOGY_RELEASE_VERSION_CONFLICT",
                    "Ontology release identity or version is already in use: " + releaseVersion);
        }
        try {
            OntologySchemaIr ir = OntologyDraftValidationExecutor.toSchemaIr(snapshot);
            byte[] tbox = tboxRuntimeMapper.toTurtle(ir);
            byte[] shapes = shaclRuntimeMapper.toTurtle(ir);
            byte[] schema = objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsBytes(ir);
            ontologyAdapter.persistTurtle(actor.tenantId(), releaseVersion, tbox);
            ontologyAdapter.persistShapes(actor.tenantId(), releaseVersion, shapes);
            ontologyAdapter.persistSchemaIr(actor.tenantId(), releaseVersion, schema);
        } catch (RuntimeException failure) {
            cleanupArtifacts(actor.tenantId(), releaseVersion, failure);
            throw new OntologyPublicationException(503, "ONTOLOGY_RELEASE_ARTIFACTS_UNAVAILABLE",
                    "Ontology release artifacts could not be stored", failure);
        } catch (Exception failure) {
            cleanupArtifacts(actor.tenantId(), releaseVersion, failure);
            throw new OntologyPublicationException(503, "ONTOLOGY_RELEASE_ARTIFACTS_UNAVAILABLE",
                    "Ontology release artifacts could not be stored", failure);
        }
        return view(publication, ontologyVersion);
    }

    public List<ReleaseView> listReleases(String ontologyId) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        List<OntologyVersion> releases = metadataRepository.findAll(actor.tenantId()).stream()
                .filter(version -> ontologyId.equals(version.ontologyId()))
                .sorted(Comparator.comparing(OntologyVersion::createdAt)
                        .reversed().thenComparing(version -> value(version.releaseId())))
                .toList();
        if (releases.isEmpty()) {
            throw new OntologyPublicationException(404, "RESOURCE_NOT_FOUND",
                    "Ontology releases not found: " + ontologyId);
        }
        return releases.stream()
                .map(version -> view(publicationRepository.findByReleaseId(
                        actor.tenantId(), version.releaseId()).orElse(null), version))
                .toList();
    }

    public ReleaseView getRelease(String ontologyId, String releaseId) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        OntologyVersion version = metadataRepository.findByReleaseId(actor.tenantId(), releaseId)
                .filter(found -> ontologyId.equals(found.ontologyId()))
                .orElseThrow(() -> new OntologyPublicationException(404, "RESOURCE_NOT_FOUND",
                        "Ontology release not found: " + releaseId));
        return view(publicationRepository.findByReleaseId(actor.tenantId(), releaseId).orElse(null),
                version);
    }

    public ExportArtifact exportRelease(String ontologyId, String releaseId, String format) {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        if (format != null && !format.isBlank()
                && !EXPORT_FORMAT_JSON.equalsIgnoreCase(format)) {
            throw new OntologyPublicationException(415, "UNSUPPORTED_EXPORT_FORMAT",
                    "Supported ontology release export formats: " + EXPORT_FORMAT_JSON);
        }
        OntologyVersion version = metadataRepository.findByReleaseId(actor.tenantId(), releaseId)
                .filter(found -> ontologyId.equals(found.ontologyId()))
                .orElseThrow(() -> new OntologyPublicationException(404, "RESOURCE_NOT_FOUND",
                        "Ontology release not found: " + releaseId));
        OntologyDraftPublication publication = publicationRepository.findByReleaseId(
                        actor.tenantId(), releaseId)
                .orElseThrow(() -> new OntologyPublicationException(404, "RESOURCE_NOT_FOUND",
                        "Exportable draft publication not found for release: " + releaseId));
        String canonicalSnapshot = canonicalSnapshot(publication.snapshot());
        String contentDigest = validationService.contentDigest(publication.snapshot());
        String releaseDigest = releaseDigest(canonicalSnapshot);
        if (!contentDigest.equals(publication.contentDigest())
                || !releaseDigest.equals(publication.releaseDigest())
                || !releaseDigest.equals(version.releaseDigest())) {
            throw new OntologyPublicationException(500, "ONTOLOGY_RELEASE_EVIDENCE_INVALID",
                    "Stored ontology release evidence failed canonical verification: " + releaseId);
        }
        byte[] bytes = canonicalSnapshot.getBytes(StandardCharsets.UTF_8);
        String filename = ontologyId + "-" + releaseId + "." + EXPORT_FORMAT_JSON;
        return new ExportArtifact(bytes, filename, "application/json", releaseId,
                releaseDigest, contentDigest);
    }

    private static String requireVersion(String version) {
        if (version == null || !RELEASE_VERSION.matcher(version).matches()
                || "active".equalsIgnoreCase(version)) {
            throw new IllegalArgumentException(
                    "version must be 1-32 URI-safe characters and must not be an active alias");
        }
        return version;
    }

    private static OntologyDraftSnapshot snapshot(OntologyDraft draft) {
        return new OntologyDraftSnapshot(
                draft.ontologyId(), draft.revision(), draft.name(), draft.description(),
                draft.namespaces(), draft.classes(), draft.properties());
    }

    private String canonicalSnapshot(OntologyDraftSnapshot snapshot) {
        try {
            return manifestDigest.canonicalizeDocument(MAPPER.valueToTree(snapshot));
        } catch (IllegalArgumentException failure) {
            throw new IllegalStateException("Ontology draft snapshot could not be canonicalized", failure);
        }
    }

    private static String releaseDigest(String canonicalSnapshot) {
        return OntologyDigest.releaseDigest(RELEASE_DIGEST_FORMAT, Map.of(
                "snapshot", canonicalSnapshot.getBytes(StandardCharsets.UTF_8)));
    }

    private void cleanupArtifacts(String tenantId, String version, Exception failure) {
        try {
            ontologyAdapter.deleteVersion(tenantId, version);
        } catch (RuntimeException cleanup) {
            failure.addSuppressed(cleanup);
        }
    }

    private static ReleaseView view(OntologyDraftPublication publication, OntologyVersion version) {
        return new ReleaseView(
                version.releaseId(), version.ontologyId(), version.version(), version.label(),
                version.description(), version.status(), version.releaseDigest(),
                publication == null ? null : publication.contentDigest(),
                publication == null ? null : publication.draftRevision(),
                publication == null ? null : publication.validationRunId(),
                publication == null ? null : publication.validationResultDigest(),
                publication == null ? null : publication.validatorVersion(),
                publication == null ? null : publication.rulesetVersion(),
                publication == null ? null : publication.publishedBy(),
                version.createdAt(),
                publication == null ? List.of() : List.of(EXPORT_FORMAT_JSON));
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }

    public record ReleaseView(
            String releaseId,
            String ontologyId,
            String version,
            String label,
            String description,
            String status,
            String releaseDigest,
            String contentDigest,
            Long draftRevision,
            String validationRunId,
            String validationResultDigest,
            String validatorVersion,
            String rulesetVersion,
            String publishedBy,
            Instant createdAt,
            List<String> exportFormats
    ) {
    }

    public record ExportArtifact(
            byte[] bytes,
            String filename,
            String contentType,
            String releaseId,
            String releaseDigest,
            String contentDigest
    ) {
        public ExportArtifact {
            Objects.requireNonNull(bytes, "bytes");
        }
    }
}
