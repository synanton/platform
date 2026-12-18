package org.synanton.syntology.api.rest;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationRun;
import org.synanton.syntology.domain.service.OntologyDraftValidationService;

import java.net.URI;
import java.util.List;

/** Exact-draft-snapshot validation submission, historical retrieval, and listing. */
@RestController
@RequestMapping("/api/v1/ontologies")
public class OntologyDraftValidationController {
    private final OntologyDraftValidationService validationService;
    private final ObjectMapper strictMapper;

    public OntologyDraftValidationController(
            OntologyDraftValidationService validationService,
            ObjectMapper objectMapper
    ) {
        this.validationService = validationService;
        this.strictMapper = objectMapper.copy()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
    }

    @PostMapping("/{ontologyId}/draft/validations")
    public ResponseEntity<OntologyDraftValidationRun> submit(
            @PathVariable String ontologyId,
            @RequestBody JsonNode body
    ) {
        SubmitValidationRequest request = convert(body);
        if (request.draftRevision() == null) {
            throw new IllegalArgumentException("draftRevision is required");
        }
        OntologyDraftValidationRun run =
                validationService.submit(ontologyId, request.draftRevision());
        return ResponseEntity.accepted()
                .location(URI.create("/api/v1/ontologies/" + ontologyId
                        + "/draft/validations/" + run.validationRunId()))
                .body(run);
    }

    @GetMapping("/{ontologyId}/draft/validations/{validationRunId}")
    public OntologyDraftValidationRun get(
            @PathVariable String ontologyId,
            @PathVariable String validationRunId
    ) {
        return validationService.getRun(ontologyId, validationRunId);
    }

    @GetMapping("/{ontologyId}/draft/validations")
    public List<OntologyDraftValidationRun> list(@PathVariable String ontologyId) {
        return validationService.listRuns(ontologyId);
    }

    private SubmitValidationRequest convert(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw new IllegalArgumentException("Malformed request input");
        }
        try {
            return strictMapper.treeToValue(body, SubmitValidationRequest.class);
        } catch (Exception malformed) {
            throw new IllegalArgumentException("Malformed request input");
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record SubmitValidationRequest(Long draftRevision) {
    }
}
