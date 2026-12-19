package org.synanton.synflux.extraction.ontology;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class HttpSyntologyOntologyReleaseResolverTest {

    @Test
    void selectsConfiguredOntologyInsteadOfTenantDefault() throws Exception {
        AtomicReference<String> query = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/tenants/tenant-a/active-ontology-version", exchange -> {
            query.set(exchange.getRequestURI().getQuery());
            byte[] body = ("{\"releaseId\":\"release-it-books\","
                    + "\"releaseDigest\":\"" + "a".repeat(64) + "\"}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            var resolver = new HttpSyntologyOntologyReleaseResolver(
                    "http://127.0.0.1:" + server.getAddress().getPort(),
                    "it-books", new ObjectMapper());

            Optional<OntologyRelease> release = resolver.resolve("tenant-a");

            assertThat(release).isPresent();
            assertThat(release.get().releaseId()).isEqualTo("release-it-books");
            assertThat(release.get().ontologyId()).isEqualTo("it-books");
            assertThat(release.get().bindingSource())
                    .isEqualTo(HttpSyntologyOntologyReleaseResolver.BINDING_SOURCE_LEGACY_ACTIVE_DEFAULT);
            assertThat(query.get()).isEqualTo("ontologyId=it-books");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void resolvesExactProjectReleaseModuleWithoutUsingActiveAlias() throws Exception {
        AtomicReference<String> requestedPath = new AtomicReference<>();
        AtomicReference<String> activePath = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/tenants/tenant-a/project-releases/", exchange -> {
            requestedPath.set(exchange.getRequestURI().getPath());
            byte[] body = ("{\"projectReleaseId\":\"project-release-1\","
                    + "\"projectReleaseDigest\":\"sha256:" + "1".repeat(64) + "\","
                    + "\"ontologyId\":\"it-books\",\"releaseId\":\"release-project-module\","
                    + "\"releaseDigest\":\"" + "a".repeat(64) + "\"}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/v1/tenants/tenant-a/active-ontology-version", exchange -> {
            activePath.set(exchange.getRequestURI().getPath());
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.start();
        try {
            var resolver = new HttpSyntologyOntologyReleaseResolver(
                    "http://127.0.0.1:" + server.getAddress().getPort(),
                    "it-books", "project-release-1", new ObjectMapper(), null);

            Optional<OntologyRelease> release = resolver.resolve("tenant-a");

            assertThat(release).contains(new OntologyRelease(
                    "release-project-module", "a".repeat(64),
                    "project-release-1", "sha256:" + "1".repeat(64),
                    "it-books", HttpSyntologyOntologyReleaseResolver.BINDING_SOURCE_EXPLICIT_PROJECT_RELEASE));
            assertThat(requestedPath.get()).isEqualTo(
                    "/v1/tenants/tenant-a/project-releases/project-release-1/ontology-modules/it-books");
            assertThat(activePath.get()).isNull();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void missingExplicitProjectModuleFailsClosedWithoutQueryingActiveDefault() throws Exception {
        AtomicReference<String> activePath = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/tenants/tenant-a/project-releases/", exchange -> {
            byte[] body = "{\"error\":\"project_release_not_found\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(404, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/v1/tenants/tenant-a/active-ontology-version", exchange -> {
            activePath.set(exchange.getRequestURI().getPath());
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.start();
        try {
            var resolver = new HttpSyntologyOntologyReleaseResolver(
                    "http://127.0.0.1:" + server.getAddress().getPort(),
                    "it-books", "project-release-missing", new ObjectMapper(), null);

            org.assertj.core.api.Assertions.assertThatThrownBy(() -> resolver.resolve("tenant-a"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Explicit project release not found");
            assertThat(activePath.get()).isNull();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void distinguishesMissingAuthorizedModuleAndNeverQueriesActiveDefault() throws Exception {
        AtomicReference<String> activePath = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/tenants/tenant-a/project-releases/", exchange -> {
            byte[] body = "{\"error\":\"ontology_module_not_found\",\"ontologyId\":\"it-books\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(404, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/v1/tenants/tenant-a/active-ontology-version", exchange -> {
            activePath.set(exchange.getRequestURI().getPath());
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.start();
        try {
            var resolver = new HttpSyntologyOntologyReleaseResolver(
                    "http://127.0.0.1:" + server.getAddress().getPort(),
                    "it-books", "project-release-1", new ObjectMapper(), null);

            org.assertj.core.api.Assertions.assertThatThrownBy(() -> resolver.resolve("tenant-a"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("ontology module not found");
            assertThat(activePath.get()).isNull();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsMalformedProjectDigestEvidenceDistinctly() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/tenants/tenant-a/project-releases/", exchange -> {
            byte[] body = ("{\"projectReleaseId\":\"project-release-1\","
                    + "\"projectReleaseDigest\":\"not-a-sha256-digest\","
                    + "\"ontologyId\":\"it-books\",\"releaseId\":\"release-project-module\","
                    + "\"releaseDigest\":\"" + "a".repeat(64) + "\"}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            var resolver = new HttpSyntologyOntologyReleaseResolver(
                    "http://127.0.0.1:" + server.getAddress().getPort(),
                    "it-books", "project-release-1", new ObjectMapper(), null);

            org.assertj.core.api.Assertions.assertThatThrownBy(() -> resolver.resolve("tenant-a"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("invalid digest evidence");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsProjectModuleResponseThatDoesNotMatchBinding() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/tenants/tenant-a/project-releases/", exchange -> {
            byte[] body = ("{\"projectReleaseId\":\"other-release\","
                    + "\"projectReleaseDigest\":\"sha256:" + "1".repeat(64) + "\","
                    + "\"ontologyId\":\"it-books\",\"releaseId\":\"release-project-module\","
                    + "\"releaseDigest\":\"" + "a".repeat(64) + "\"}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            var resolver = new HttpSyntologyOntologyReleaseResolver(
                    "http://127.0.0.1:" + server.getAddress().getPort(),
                    "it-books", "project-release-1", new ObjectMapper(), null);

            org.assertj.core.api.Assertions.assertThatThrownBy(() -> resolver.resolve("tenant-a"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("does not match");
        } finally {
            server.stop(0);
        }
    }
}
