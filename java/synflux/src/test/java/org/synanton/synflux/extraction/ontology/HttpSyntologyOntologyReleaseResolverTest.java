package org.synanton.synflux.extraction.ontology;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HttpSyntologyOntologyReleaseResolverTest {

    private static final String PATH = "/api/v1/ontology-bindings/resolve";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void resolvesWorkspaceDefaultBindingAndNormalizesExactDigests() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<String> requestPath = new AtomicReference<>();
        HttpServer server = server(200, workspaceResponse("release-it-books", "a".repeat(64),
                "binding-1", 3L, "project-release-1", "sha256:" + "b".repeat(64)), requestPath, requestBody);
        try {
            var resolver = new HttpSyntologyOntologyReleaseResolver(
                    baseUrl(server), "it-books", new ObjectMapper());

            Optional<OntologyRelease> release = resolver.resolve("tenant-a");

            assertThat(requestPath.get()).isEqualTo(PATH);
            JsonNode request = MAPPER.readTree(requestBody.get());
            assertThat(request.path("legacyDefaultOntologyId").asText()).isEqualTo("it-books");
            assertThat(request.has("legacyProcessSelection")).isFalse();
            assertThat(release).isPresent();
            assertThat(release.get().releaseId()).isEqualTo("release-it-books");
            assertThat(release.get().releaseDigest()).isEqualTo("a".repeat(64));
            assertThat(release.get().ontologyId()).isEqualTo("it-books");
            assertThat(release.get().projectReleaseId()).isEqualTo("project-release-1");
            assertThat(release.get().projectReleaseDigest()).isEqualTo("sha256:" + "b".repeat(64));
            assertThat(release.get().bindingSource())
                    .isEqualTo(HttpSyntologyOntologyReleaseResolver.BINDING_SOURCE_WORKSPACE_DEFAULT);
            assertThat(release.get().bindingId()).isEqualTo("binding-1");
            assertThat(release.get().bindingRevision()).isEqualTo(3L);
            assertThat(release.get().bindingScopeType()).isEqualTo("WORKSPACE_DEFAULT");
            assertThat(release.get().bindingScopeKey()).isEqualTo("tenant-a");
            assertThat(release.get().bindingContractVersion())
                    .isEqualTo(HttpSyntologyOntologyReleaseResolver.SUPPORTED_BINDING_CONTRACT_VERSION);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void preservesLegacyActiveBehaviorWhenResolverReportsNoLegacyRelease() throws Exception {
        HttpServer server = server(404, "{\"code\":\"RESOURCE_NOT_FOUND\","
                + "\"message\":\"No legacy active ontology release is available\","
                + "\"contractVersion\":\"ontology-binding-resolution-v1\",\"diagnostics\":[]}",
                new AtomicReference<>(), new AtomicReference<>());
        try {
            var resolver = new HttpSyntologyOntologyReleaseResolver(
                    baseUrl(server), "it-books", new ObjectMapper());

            assertThat(resolver.resolve("tenant-a")).isEmpty();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void resolvesLegacyActiveDefaultResponse() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        HttpServer server = server(200, """
                {"bindingSource":"LEGACY_ACTIVE_DEFAULT","scopeType":null,"scopeKey":null,
                 "bindingId":null,"bindingRevision":null,"projectReleaseId":null,
                 "projectReleaseDigest":null,"ontologyId":"it-books",
                 "ontologyReleaseId":"legacy-release-1","ontologyReleaseDigest":"%s",
                 "contractVersion":"ontology-binding-resolution-v1","diagnostics":[]}
                """.formatted("c".repeat(64)), new AtomicReference<>(), requestBody);
        try {
            var resolver = new HttpSyntologyOntologyReleaseResolver(
                    baseUrl(server), "it-books", new ObjectMapper());

            OntologyRelease release = resolver.resolve("tenant-a").orElseThrow();

            assertThat(release.releaseId()).isEqualTo("legacy-release-1");
            assertThat(release.releaseDigest()).isEqualTo("c".repeat(64));
            assertThat(release.projectReleaseId()).isNull();
            assertThat(release.bindingId()).isNull();
            assertThat(release.bindingRevision()).isNull();
            assertThat(release.bindingSource())
                    .isEqualTo(HttpSyntologyOntologyReleaseResolver.BINDING_SOURCE_LEGACY_ACTIVE_DEFAULT);
            assertThat(MAPPER.readTree(requestBody.get()).path("legacyDefaultOntologyId").asText())
                    .isEqualTo("it-books");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void sendsLegacyExplicitSelectionAndResolvesExactProjectModule() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        HttpServer server = server(200, """
                {"bindingSource":"EXPLICIT_PROJECT_RELEASE","scopeType":null,"scopeKey":null,
                 "bindingId":null,"bindingRevision":null,"projectReleaseId":"project-release-1",
                 "projectReleaseDigest":"sha256:%s","ontologyId":"it-books",
                 "ontologyReleaseId":"release-project-module","ontologyReleaseDigest":"%s",
                 "contractVersion":"ontology-binding-resolution-v1","diagnostics":[]}
                """.formatted("1".repeat(64), "a".repeat(64)), new AtomicReference<>(), requestBody);
        try {
            var resolver = new HttpSyntologyOntologyReleaseResolver(
                    baseUrl(server), "it-books", "project-release-1", new ObjectMapper(), null);

            Optional<OntologyRelease> release = resolver.resolve("tenant-a");

            JsonNode request = MAPPER.readTree(requestBody.get());
            assertThat(request.path("legacyProcessSelection").path("projectReleaseId").asText())
                    .isEqualTo("project-release-1");
            assertThat(request.path("legacyProcessSelection").path("ontologyId").asText())
                    .isEqualTo("it-books");
            assertThat(release).isPresent();
            assertThat(release.get()).satisfies(resolved -> {
                assertThat(resolved.releaseId()).isEqualTo("release-project-module");
                assertThat(resolved.releaseDigest()).isEqualTo("a".repeat(64));
                assertThat(resolved.projectReleaseId()).isEqualTo("project-release-1");
                assertThat(resolved.projectReleaseDigest()).isEqualTo("sha256:" + "1".repeat(64));
                assertThat(resolved.ontologyId()).isEqualTo("it-books");
                assertThat(resolved.bindingSource())
                        .isEqualTo(HttpSyntologyOntologyReleaseResolver.BINDING_SOURCE_EXPLICIT_PROJECT_RELEASE);
                assertThat(resolved.bindingId()).isNull();
                assertThat(resolved.bindingRevision()).isNull();
                assertThat(resolved.bindingContractVersion())
                        .isEqualTo(HttpSyntologyOntologyReleaseResolver.SUPPORTED_BINDING_CONTRACT_VERSION);
            });
        } finally {
            server.stop(0);
        }
    }

    @Test
    void revokedAmbiguousAndDigestMismatchFailClosedWithStableCodes() throws Exception {
        assertFailure(409, "BINDING_REVOKED", "Ontology binding is revoked", "BINDING_REVOKED");
        assertFailure(409, "BINDING_AMBIGUOUS", "Explicit selections identify different targets",
                "BINDING_AMBIGUOUS");
        assertFailure(409, "BINDING_DIGEST_MISMATCH", "Configured binding target no longer matches",
                "BINDING_DIGEST_MISMATCH");
        assertFailure(404, "BINDING_PROJECT_RELEASE_NOT_FOUND", "Project release is not available",
                "Explicit project release not found");
        assertFailure(404, "BINDING_ONTOLOGY_MODULE_NOT_FOUND", "Ontology module is not contained",
                "Explicit project release ontology module not found");
    }

    @Test
    void redactedCrossTenantResponseDoesNotLeakForeignIdentifiers() throws Exception {
        String foreignRelease = "release:foreign-secret:1";
        String foreignDigest = "f".repeat(64);
        String response = """
                {"code":"BINDING_PROJECT_RELEASE_NOT_FOUND",
                 "message":"Project release is not available",
                 "contractVersion":"ontology-binding-resolution-v1",
                 "diagnostics":[{"slot":"EXPLICIT","source":"EXPLICIT_PROJECT_RELEASE",
                   "outcome":"UNAVAILABLE","visibility":"REDACTED","code":"CANDIDATE_UNAVAILABLE",
                   "message":"Candidate is unavailable","scopeType":null,"scopeKey":null,
                   "bindingId":null,"bindingRevision":null,"projectReleaseId":null,
                   "projectReleaseDigest":null,"ontologyId":null,"ontologyReleaseId":null,
                   "ontologyReleaseDigest":null}]}
                """;
        HttpServer server = server(404, response, new AtomicReference<>(), new AtomicReference<>());
        try {
            var resolver = new HttpSyntologyOntologyReleaseResolver(
                    baseUrl(server), "it-books", foreignRelease, new ObjectMapper(), null);

            assertThatThrownBy(() -> resolver.resolve("tenant-b"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("BINDING_PROJECT_RELEASE_NOT_FOUND")
                    .hasMessageNotContaining(foreignRelease)
                    .hasMessageNotContaining(foreignDigest);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void malformedResponseEvidenceFailsClosed() throws Exception {
        assertMalformed("""
                {"bindingSource":"WORKSPACE_DEFAULT","scopeType":"WORKSPACE_DEFAULT",
                 "scopeKey":"tenant-a","bindingId":"binding-1","bindingRevision":1,
                 "projectReleaseId":"project-release-1","projectReleaseDigest":"not-a-digest",
                 "ontologyId":"it-books","ontologyReleaseId":"release-1",
                 "ontologyReleaseDigest":"%s","contractVersion":"ontology-binding-resolution-v1"}
                """.formatted("a".repeat(64)), "invalid project release digest");
        assertMalformed("""
                {"bindingSource":"WORKSPACE_DEFAULT","scopeType":"WORKSPACE_DEFAULT",
                 "scopeKey":"tenant-a","bindingId":null,"bindingRevision":null,
                 "projectReleaseId":"project-release-1","projectReleaseDigest":"sha256:%s",
                 "ontologyId":"it-books","ontologyReleaseId":"release-1",
                 "ontologyReleaseDigest":"%s","contractVersion":"ontology-binding-resolution-v1"}
                """.formatted("b".repeat(64), "a".repeat(64)), "missing binding identity");
        assertMalformed("""
                {"bindingSource":"LEGACY_ACTIVE_DEFAULT","ontologyId":"it-books",
                 "ontologyReleaseId":"release-1","ontologyReleaseDigest":"%s",
                 "contractVersion":"ontology-binding-resolution-v2"}
                """.formatted("a".repeat(64)), "unsupported contract version");
    }

    private static void assertFailure(int status, String code, String message, String expected)
            throws Exception {
        HttpServer server = server(status, """
                {"code":"%s","message":"%s","contractVersion":"ontology-binding-resolution-v1",
                 "diagnostics":[]}
                """.formatted(code, message), new AtomicReference<>(), new AtomicReference<>());
        try {
            var resolver = new HttpSyntologyOntologyReleaseResolver(
                    baseUrl(server), "it-books", new ObjectMapper());
            assertThatThrownBy(() -> resolver.resolve("tenant-a"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(code)
                    .hasMessageContaining(expected);
        } finally {
            server.stop(0);
        }
    }

    private static void assertMalformed(String response, String expected) throws Exception {
        HttpServer server = server(200, response, new AtomicReference<>(), new AtomicReference<>());
        try {
            var resolver = new HttpSyntologyOntologyReleaseResolver(
                    baseUrl(server), "it-books", new ObjectMapper());
            assertThatThrownBy(() -> resolver.resolve("tenant-a"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(expected);
        } finally {
            server.stop(0);
        }
    }

    private static String workspaceResponse(
            String releaseId, String releaseDigest, String bindingId, long bindingRevision,
            String projectReleaseId, String projectReleaseDigest) {
        return """
                {"bindingSource":"WORKSPACE_DEFAULT","scopeType":"WORKSPACE_DEFAULT",
                 "scopeKey":"tenant-a","bindingId":"%s","bindingRevision":%d,
                 "projectReleaseId":"%s","projectReleaseDigest":"%s","ontologyId":"it-books",
                 "ontologyReleaseId":"%s","ontologyReleaseDigest":"sha256:%s",
                 "contractVersion":"ontology-binding-resolution-v1","diagnostics":[]}
                """.formatted(bindingId, bindingRevision, projectReleaseId, projectReleaseDigest,
                releaseId, releaseDigest);
    }

    private static HttpServer server(int status, String body,
                                     AtomicReference<String> path, AtomicReference<String> requestBody)
            throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(PATH, exchange -> {
            path.set(exchange.getRequestURI().getPath());
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return server;
    }

    private static String baseUrl(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }
}
