package org.synanton.synflux.extraction.ontology;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.synanton.common.jwt.ServiceTokenMinter;
import org.springframework.web.util.UriUtils;

/** Resolves the active or explicitly project-pinned Syntology ontology release for extraction. */
public final class HttpSyntologyOntologyReleaseResolver implements OntologyReleaseResolver {
    public static final String BINDING_SOURCE_EXPLICIT_PROJECT_RELEASE = "EXPLICIT_PROJECT_RELEASE";
    public static final String BINDING_SOURCE_LEGACY_ACTIVE_DEFAULT = "LEGACY_ACTIVE_DEFAULT";
    private static final Pattern SHA256 = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern PREFIXED_SHA256 = Pattern.compile("^sha256:[0-9a-f]{64}$");

    private final HttpClient client;
    private final String baseUrl;
    private final String ontologyId;
    private final String projectReleaseId;
    private final ObjectMapper mapper;
    private final ServiceTokenMinter tokenMinter;

    public HttpSyntologyOntologyReleaseResolver(String baseUrl, String ontologyId, ObjectMapper mapper) {
        this(baseUrl, ontologyId, null, mapper, null);
    }

    public HttpSyntologyOntologyReleaseResolver(String baseUrl, String ontologyId, ObjectMapper mapper,
                                                ServiceTokenMinter tokenMinter) {
        this(baseUrl, ontologyId, null, mapper, tokenMinter);
    }

    public HttpSyntologyOntologyReleaseResolver(String baseUrl, String ontologyId, String projectReleaseId,
                                                ObjectMapper mapper, ServiceTokenMinter tokenMinter) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.ontologyId = ontologyId == null || ontologyId.isBlank() ? "supply-chain" : ontologyId;
        this.projectReleaseId = projectReleaseId == null || projectReleaseId.isBlank() ? null : projectReleaseId;
        this.mapper = mapper;
        this.tokenMinter = tokenMinter;
        this.client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(10)).build();
    }

    @Override
    public Optional<OntologyRelease> resolve(String tenantId) {
        try {
            String path = projectReleaseId == null
                    ? activePath(tenantId)
                    : projectModulePath(tenantId);
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(15))
                    .header("X-Tenant-ID", tenantId)
                    .GET();
            if (tokenMinter != null) {
                builder.header("Authorization", "Bearer " + tokenMinter.mint(tenantId, "synflux-extraction"));
            }
            HttpResponse<String> response = client.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() == 404) {
                if (projectReleaseId != null) {
                    throw explicitBindingFailure(response.body());
                }
                return Optional.empty();
            }
            if (response.statusCode() / 100 != 2) {
                throw new IllegalStateException("Syntology ontology release returned HTTP "
                        + response.statusCode() + ": " + response.body());
            }
            Map<?, ?> body = mapper.readValue(response.body(), Map.class);
            if (projectReleaseId != null) {
                return Optional.of(projectRelease(body));
            }
            String releaseId = string(body.get("releaseId"));
            if (releaseId == null || releaseId.isBlank()) {
                releaseId = string(body.get("versionRef"));
            }
            if (releaseId == null || releaseId.isBlank()) {
                throw new IllegalStateException("Syntology active release has no release identity");
            }
            return Optional.of(new OntologyRelease(releaseId, string(body.get("releaseDigest")),
                    null, null, ontologyId, BINDING_SOURCE_LEGACY_ACTIVE_DEFAULT));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Syntology ontology release lookup interrupted", e);
        } catch (Exception e) {
            if (e instanceof IllegalStateException state) {
                throw state;
            }
            throw new IllegalStateException("Syntology ontology release lookup failed: " + baseUrl, e);
        }
    }

    private IllegalStateException explicitBindingFailure(String responseBody) {
        String error = null;
        try {
            Map<?, ?> body = mapper.readValue(responseBody == null ? "{}" : responseBody, Map.class);
            error = string(body.get("error"));
        } catch (Exception ignored) {
            // Keep the failure closed with the generic explicit-binding diagnostic.
        }
        if ("ontology_module_not_found".equals(error)) {
            return new IllegalStateException(
                    "Explicit project release ontology module not found: "
                            + projectReleaseId + "/" + ontologyId);
        }
        if ("project_release_not_found".equals(error)) {
            return new IllegalStateException(
                    "Explicit project release not found: " + projectReleaseId);
        }
        return new IllegalStateException(
                "Explicit project release ontology-module binding could not be resolved: "
                        + projectReleaseId + "/" + ontologyId);
    }

    private OntologyRelease projectRelease(Map<?, ?> body) {
        String releaseId = string(body.get("releaseId"));
        String releaseDigest = string(body.get("releaseDigest"));
        String projectId = string(body.get("projectReleaseId"));
        String projectDigest = string(body.get("projectReleaseDigest"));
        String resolvedOntology = string(body.get("ontologyId"));
        if (releaseId == null || releaseId.isBlank() || releaseDigest == null || releaseDigest.isBlank()
                || projectDigest == null || projectDigest.isBlank()) {
            throw new IllegalStateException(
                    "Syntology project release module response is missing digest evidence");
        }
        if (!SHA256.matcher(releaseDigest).matches()
                || !PREFIXED_SHA256.matcher(projectDigest).matches()) {
            throw new IllegalStateException(
                    "Syntology project release module response has invalid digest evidence");
        }
        if (!projectReleaseId.equals(projectId) || !ontologyId.equals(resolvedOntology)) {
            throw new IllegalStateException(
                    "Syntology project release module response does not match the binding");
        }
        return new OntologyRelease(releaseId, releaseDigest, projectId, projectDigest,
                resolvedOntology, BINDING_SOURCE_EXPLICIT_PROJECT_RELEASE);
    }

    private String activePath(String tenantId) {
        return "/v1/tenants/" + URLEncoder.encode(tenantId, StandardCharsets.UTF_8)
                + "/active-ontology-version?ontologyId=" + URLEncoder.encode(ontologyId, StandardCharsets.UTF_8);
    }

    private String projectModulePath(String tenantId) {
        return "/v1/tenants/" + pathSegment(tenantId)
                + "/project-releases/" + pathSegment(projectReleaseId)
                + "/ontology-modules/" + pathSegment(ontologyId);
    }

    private static String pathSegment(String value) {
        return UriUtils.encodePathSegment(value, StandardCharsets.UTF_8);
    }

    private static String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
