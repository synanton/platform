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
            assertThat(query.get()).isEqualTo("ontologyId=it-books");
        } finally {
            server.stop(0);
        }
    }
}
