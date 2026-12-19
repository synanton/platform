package org.synanton.extraction.compiler;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Objects;

/**
 * Pinned input for the OGCE schema compiler contract (#827). Mutable labels and active-version
 * aliases are deliberately absent: the immutable release identity and stored IR are authoritative.
 */
public record SchemaCompileRequest(
    String schemaFormatVersion,
    String compilerVersion,
    String ontologyId,
    String releaseId,
    String releaseDigest,
    String irDigest,
    JsonNode ontologyIr
) {
    public SchemaCompileRequest {
        Objects.requireNonNull(ontologyIr, "ontologyIr");
    }

    /** Builds a request from a previously resolved immutable release and stored IR. */
    public static SchemaCompileRequest fromRelease(
        ReleaseIdentity release,
        JsonNode ontologyIr,
        String compilerVersion,
        String schemaFormatVersion
    ) {
        Objects.requireNonNull(release, "release");
        Objects.requireNonNull(ontologyIr, "ontologyIr");
        return new SchemaCompileRequest(
            schemaFormatVersion,
            compilerVersion,
            release.ontologyId(),
            release.releaseId(),
            release.releaseDigest(),
            CanonicalJson.sha256(ontologyIr),
            ontologyIr
        );
    }
}
