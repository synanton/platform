package org.synanton.syntology.domain.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.erdtman.jcs.JsonCanonicalizer;
import org.synanton.syntology.domain.model.project.ProjectManifest;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** RFC 8785 canonical JSON and SHA-256 identity for Project Manifest v1. */
@Service
public class ProjectManifestDigest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String DIGEST_FIELD = "manifest_digest";
    private static final String DIGEST_PREFIX = "sha256:";

    public String calculate(ProjectManifest manifest) {
        Objects.requireNonNull(manifest, "manifest is required");
        return calculate(MAPPER.valueToTree(manifest));
    }

    public String canonicalize(ProjectManifest manifest) {
        Objects.requireNonNull(manifest, "manifest is required");
        return canonicalize(MAPPER.valueToTree(manifest));
    }

    String calculate(JsonNode manifest) {
        return DIGEST_PREFIX + OntologyDigest.sha256(canonicalize(manifest).getBytes(StandardCharsets.UTF_8));
    }

    String canonicalize(JsonNode manifest) {
        if (manifest == null || !manifest.isObject()) {
            throw new IllegalArgumentException("Manifest must be a JSON object");
        }
        ObjectNode digestInput = ((ObjectNode) manifest).deepCopy();
        digestInput.remove(DIGEST_FIELD);
        return canonicalizeDocument(digestInput);
    }

    /** Canonicalize a complete JSON document without removing any fields. */
    String canonicalizeDocument(JsonNode document) {
        if (document == null) {
            throw new IllegalArgumentException("JSON document is required");
        }
        try {
            return new JsonCanonicalizer(document.toString()).getEncodedString();
        } catch (IOException ex) {
            throw new IllegalArgumentException("Manifest cannot be canonicalized using RFC 8785", ex);
        }
    }
}
