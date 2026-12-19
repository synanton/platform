package org.synanton.syntology.api.rest;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.synanton.syntology.domain.model.ontology.OntologyCatalogEntry;
import org.synanton.syntology.domain.model.ontology.OntologyDraft;
import org.synanton.syntology.domain.model.ontology.OntologyDraftClass;
import org.synanton.syntology.domain.model.ontology.OntologyDraftContent;
import org.synanton.syntology.domain.model.ontology.OntologyDraftProperty;
import org.synanton.syntology.domain.model.ontology.OntologyImportResult;
import org.synanton.syntology.domain.service.OntologyCatalogService;
import org.synanton.syntology.domain.service.OntologyDraftPublicationService;
import org.synanton.syntology.domain.service.OntologyDraftService;
import org.synanton.syntology.domain.service.OntologyImportException;
import org.synanton.syntology.domain.service.OntologyImportService;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

/** Tenant-scoped ontology catalog and optimistic-concurrency draft authoring API. */
@RestController
@RequestMapping("/api/v1/ontologies")
public class OntologyCatalogController {
    private final OntologyCatalogService catalogService;
    private final OntologyDraftService draftService;
    private final OntologyImportService importService;
    private final OntologyDraftPublicationService publicationService;
    private final ObjectMapper strictMapper;

    public OntologyCatalogController(
            OntologyCatalogService catalogService,
            OntologyDraftService draftService,
            OntologyImportService importService,
            OntologyDraftPublicationService publicationService,
            ObjectMapper objectMapper
    ) {
        this.catalogService = catalogService;
        this.draftService = draftService;
        this.importService = importService;
        this.publicationService = publicationService;
        this.strictMapper = objectMapper.copy()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    @GetMapping
    public List<OntologyCatalogEntry> listOntologies() {
        return catalogService.listOntologies();
    }

    @GetMapping("/{ontologyId}")
    public OntologyCatalogEntry getOntology(@PathVariable String ontologyId) {
        return catalogService.getOntology(ontologyId);
    }

    @PostMapping
    public ResponseEntity<OntologyDraft> createOntology(
            @RequestBody JsonNode body) {
        CreateOntologyRequest request = convert(body, CreateOntologyRequest.class);
        OntologyDraft draft = draftService.createOntologyDraft(
                request.ontologyId(), request.content());
        return ResponseEntity.created(URI.create(
                "/api/v1/ontologies/" + draft.ontologyId() + "/draft")).body(draft);
    }

    @PostMapping("/{ontologyId}/draft")
    public ResponseEntity<OntologyDraft> createDraft(
            @PathVariable String ontologyId,
            @RequestBody JsonNode body) {
        CreateDraftRequest request = convert(body, CreateDraftRequest.class);
        OntologyDraft draft = draftService.createDraftForExisting(
                ontologyId, new OntologyDraftContent(
                        request.name(), request.description(), request.namespaces(),
                        request.classes(), request.properties()));
        return ResponseEntity.created(URI.create(
                "/api/v1/ontologies/" + ontologyId + "/draft")).body(draft);
    }

    @GetMapping("/{ontologyId}/draft")
    public OntologyDraft getDraft(@PathVariable String ontologyId) {
        return draftService.getDraft(ontologyId);
    }

    @PostMapping(value = "/{ontologyId}/draft/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public OntologyImportResult importDraft(
            @PathVariable String ontologyId,
            @RequestParam(required = false) String format,
            @RequestParam(required = false) Long expectedRevision,
            @RequestParam(required = false) String entry,
            @RequestPart("file") MultipartFile file
    ) {
        if (format == null || format.isBlank()) {
            throw new IllegalArgumentException("format is required (turtle or hcl)");
        }
        if (expectedRevision != null && expectedRevision < 1) {
            throw new IllegalArgumentException("expectedRevision must be at least 1");
        }
        if (file.getSize() > OntologyImportService.MAX_IMPORT_BYTES) {
            throw new OntologyImportException(List.of(
                    new org.synanton.syntology.domain.model.ontology.OntologyDraftDiagnostic(
                            "import_too_large", "/file", file.getOriginalFilename(),
                            "Import exceeds the " + OntologyImportService.MAX_IMPORT_BYTES
                                    + " byte limit",
                            "Reduce the artifact size or split the ontology into modules.")));
        }
        try {
            return importService.importDraft(
                    ontologyId, format, file.getOriginalFilename(), entry, expectedRevision,
                    file.getBytes());
        } catch (IOException unreadable) {
            throw new OntologyImportException(List.of(
                    new org.synanton.syntology.domain.model.ontology.OntologyDraftDiagnostic(
                            "import_unreadable", "/file", file.getOriginalFilename(),
                            "Uploaded file could not be read",
                            "Retry the upload with a complete artifact.")));
        }
    }

    @PutMapping("/{ontologyId}/draft")
    public OntologyDraft updateDraft(
            @PathVariable String ontologyId,
            @RequestBody JsonNode body) {
        UpdateDraftRequest request = convert(body, UpdateDraftRequest.class);
        if (request.expectedRevision() == null || request.expectedRevision() < 1) {
            throw new IllegalArgumentException("expectedRevision must be at least 1");
        }
        return draftService.updateDraft(
                ontologyId, request.expectedRevision(), new OntologyDraftContent(
                        request.name(), request.description(), request.namespaces(),
                        request.classes(), request.properties()));
    }

    @PostMapping("/{ontologyId}/draft/publications")
    public ResponseEntity<OntologyDraftPublicationService.ReleaseView> publishDraft(
            @PathVariable String ontologyId,
            @RequestBody JsonNode body
    ) {
        PublishOntologyDraftRequest request = convert(body, PublishOntologyDraftRequest.class);
        if (request.draftRevision() == null) {
            throw new IllegalArgumentException("draftRevision is required");
        }
        OntologyDraftPublicationService.ReleaseView view = publicationService.publishDraft(
                ontologyId, request.draftRevision(), request.validationRunId(),
                request.version(), request.label(), request.description());
        return ResponseEntity.created(URI.create(
                "/api/v1/ontologies/" + ontologyId + "/releases/" + view.releaseId())).body(view);
    }

    @GetMapping("/{ontologyId}/releases")
    public List<OntologyDraftPublicationService.ReleaseView> listReleases(
            @PathVariable String ontologyId
    ) {
        return publicationService.listReleases(ontologyId);
    }

    @GetMapping("/{ontologyId}/releases/{releaseId}")
    public OntologyDraftPublicationService.ReleaseView getRelease(
            @PathVariable String ontologyId,
            @PathVariable String releaseId
    ) {
        return publicationService.getRelease(ontologyId, releaseId);
    }

    @GetMapping("/{ontologyId}/releases/{releaseId}/export")
    public ResponseEntity<byte[]> exportRelease(
            @PathVariable String ontologyId,
            @PathVariable String releaseId,
            @RequestParam(required = false, defaultValue = "json") String format
    ) {
        OntologyDraftPublicationService.ExportArtifact artifact =
                publicationService.exportRelease(ontologyId, releaseId, format);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(artifact.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + artifact.filename() + "\"")
                .header("X-Synanton-Release-Id", artifact.releaseId())
                .header("X-Synanton-Release-Digest", artifact.releaseDigest())
                .header("X-Synanton-Content-Digest", artifact.contentDigest())
                .body(artifact.bytes());
    }

    private <T> T convert(JsonNode body, Class<T> type) {
        if (body == null || !body.isObject()) {
            throw new IllegalArgumentException("Malformed request input");
        }
        try {
            return strictMapper.treeToValue(body, type);
        } catch (Exception malformed) {
            throw new IllegalArgumentException("Malformed request input");
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record CreateOntologyRequest(
            String ontologyId,
            String name,
            String description,
            List<String> namespaces,
            List<OntologyDraftClass> classes,
            List<OntologyDraftProperty> properties
    ) {
        OntologyDraftContent content() {
            return new OntologyDraftContent(
                    name, description, namespaces, classes, properties);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record CreateDraftRequest(
            String name,
            String description,
            List<String> namespaces,
            List<OntologyDraftClass> classes,
            List<OntologyDraftProperty> properties
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record PublishOntologyDraftRequest(
            Long draftRevision,
            String validationRunId,
            String version,
            String label,
            String description
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record UpdateDraftRequest(
            Long expectedRevision,
            String name,
            String description,
            List<String> namespaces,
            List<OntologyDraftClass> classes,
            List<OntologyDraftProperty> properties
    ) {
    }
}
