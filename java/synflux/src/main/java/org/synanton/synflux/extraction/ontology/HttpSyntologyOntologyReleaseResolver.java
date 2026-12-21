package org.synanton.synflux.extraction.ontology;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.synanton.common.jwt.ServiceTokenMinter;

/** Resolves the pinned Syntology ontology binding for extraction. */
public final class HttpSyntologyOntologyReleaseResolver implements OntologyReleaseResolver {
    public static final String BINDING_SOURCE_EXPLICIT_RUN = "EXPLICIT_RUN";
    public static final String BINDING_SOURCE_EXPLICIT_PROJECT_RELEASE = "EXPLICIT_PROJECT_RELEASE";
    public static final String BINDING_SOURCE_WORKSPACE_DEFAULT = "WORKSPACE_DEFAULT";
    public static final String BINDING_SOURCE_LEGACY_ACTIVE_DEFAULT = "LEGACY_ACTIVE_DEFAULT";
    public static final String SUPPORTED_BINDING_CONTRACT_VERSION = "ontology-binding-resolution-v1";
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
            HttpRequest.Builder builder = HttpRequest.newBuilder(
                            URI.create(baseUrl + "/api/v1/ontology-bindings/resolve"))
                    .timeout(Duration.ofSeconds(15))
                    .header("X-Tenant-ID", tenantId)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            mapper.writeValueAsString(requestBody()), StandardCharsets.UTF_8));
            if (tokenMinter != null) {
                builder.header("Authorization",
                        "Bearer " + tokenMinter.mint(tenantId, "synflux-extraction"));
            }
            HttpResponse<String> response = client.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 != 2) {
                return handleFailure(response.statusCode(), response.body());
            }
            return Optional.of(resolution(mapper.readValue(response.body(), Map.class), tenantId));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Syntology ontology binding lookup interrupted", e);
        } catch (Exception e) {
            if (e instanceof IllegalStateException state) {
                throw state;
            }
            throw new IllegalStateException("Syntology ontology binding lookup failed: " + baseUrl, e);
        }
    }

    private Map<String, Object> requestBody() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("legacyDefaultOntologyId", ontologyId);
        if (projectReleaseId != null) {
            Map<String, Object> legacySelection = new LinkedHashMap<>();
            legacySelection.put("projectReleaseId", projectReleaseId);
            legacySelection.put("ontologyId", ontologyId);
            body.put("legacyProcessSelection", legacySelection);
        }
        return body;
    }

    private Optional<OntologyRelease> handleFailure(int status, String responseBody) {
        String code = null;
        String message = null;
        try {
            Map<?, ?> body = mapper.readValue(responseBody == null ? "{}" : responseBody, Map.class);
            code = string(body.get("code"));
            message = string(body.get("message"));
        } catch (Exception ignored) {
            // Keep the failure closed with a generic stable diagnostic.
        }
        if (status == 404 && "RESOURCE_NOT_FOUND".equals(code)) {
            return Optional.empty();
        }
        throw new IllegalStateException(failureMessage(status, code, message));
    }

    private String failureMessage(int status, String code, String message) {
        String detail = switch (code == null ? "" : code) {
            case "BINDING_PROJECT_RELEASE_NOT_FOUND" -> "Explicit project release not found";
            case "BINDING_ONTOLOGY_MODULE_NOT_FOUND" ->
                    "Explicit project release ontology module not found";
            case "BINDING_REVOKED" -> "Ontology binding is revoked";
            case "BINDING_AMBIGUOUS" -> "Ontology binding is ambiguous";
            case "BINDING_DIGEST_MISMATCH" -> "Ontology binding target digest mismatch";
            case "BINDING_TARGET_INVALID" -> "Ontology binding target is invalid";
            case "BINDING_NOT_ACTIVE" -> "Ontology binding is not active";
            case "RESOURCE_NOT_FOUND" -> "Ontology binding resource not found";
            default -> "Ontology binding resolution failed";
        };
        String suffix = code == null || code.isBlank() ? "" : " [" + code + "]";
        String safeMessage = message == null || message.isBlank() ? "" : ": " + message;
        return detail + suffix + safeMessage + " (HTTP " + status + ")";
    }

    private OntologyRelease resolution(Map<?, ?> body, String tenantId) {
        String source = string(body.get("bindingSource"));
        if (source == null || source.isBlank()) {
            source = string(body.get("source"));
        }
        String scopeType = string(body.get("scopeType"));
        String scopeKey = string(body.get("scopeKey"));
        String bindingId = string(body.get("bindingId"));
        Long bindingRevision = longValue(body.get("bindingRevision"));
        String projectId = string(body.get("projectReleaseId"));
        String projectDigest = normalizeProjectDigest(string(body.get("projectReleaseDigest")));
        String resolvedOntology = string(body.get("ontologyId"));
        String releaseId = string(body.get("ontologyReleaseId"));
        String releaseDigest = normalizeOntologyDigest(string(body.get("ontologyReleaseDigest")));
        String contractVersion = string(body.get("contractVersion"));

        if (source == null || source.isBlank()) {
            throw new IllegalStateException("Syntology binding resolution response has no binding source");
        }
        if (!SUPPORTED_BINDING_CONTRACT_VERSION.equals(contractVersion)) {
            throw new IllegalStateException(
                    "Syntology binding resolution response has unsupported contract version: "
                            + contractVersion);
        }
        if (resolvedOntology == null || resolvedOntology.isBlank()
                || releaseId == null || releaseId.isBlank()
                || releaseDigest == null) {
            throw new IllegalStateException(
                    "Syntology binding resolution response is missing ontology release identity");
        }
        if ((projectId == null || projectId.isBlank()) != (projectDigest == null)) {
            throw new IllegalStateException(
                    "Syntology binding resolution response has incomplete project release evidence");
        }
        if (projectReleaseId != null && !projectReleaseId.equals(projectId)) {
            throw new IllegalStateException(
                    "Syntology binding resolution response does not match the configured project release");
        }
        if (BINDING_SOURCE_WORKSPACE_DEFAULT.equals(source)) {
            if (bindingId == null || bindingId.isBlank() || bindingRevision == null || bindingRevision <= 0
                    || scopeType == null || scopeType.isBlank()
                    || scopeKey == null || scopeKey.isBlank()
                    || projectId == null || projectId.isBlank()) {
                throw new IllegalStateException(
                        "Syntology workspace binding response is missing binding identity or project release");
            }
            if (!"WORKSPACE_DEFAULT".equals(scopeType) || !tenantId.equals(scopeKey)) {
                throw new IllegalStateException(
                        "Syntology workspace binding response scope does not match the authenticated tenant");
            }
        } else if (BINDING_SOURCE_EXPLICIT_RUN.equals(source)
                || BINDING_SOURCE_EXPLICIT_PROJECT_RELEASE.equals(source)
                || BINDING_SOURCE_LEGACY_ACTIVE_DEFAULT.equals(source)) {
            if (bindingId != null || bindingRevision != null || scopeType != null || scopeKey != null) {
                throw new IllegalStateException(
                        "Syntology non-persistent binding response unexpectedly carries binding identity");
            }
            if (!BINDING_SOURCE_LEGACY_ACTIVE_DEFAULT.equals(source)
                    && (projectId == null || projectId.isBlank())) {
                throw new IllegalStateException(
                        "Syntology explicit binding response is missing project release identity");
            }
            if (BINDING_SOURCE_LEGACY_ACTIVE_DEFAULT.equals(source) && projectId != null) {
                throw new IllegalStateException(
                        "Syntology legacy binding response unexpectedly carries project release identity");
            }
        } else {
            throw new IllegalStateException(
                    "Syntology binding resolution response has unknown binding source: " + source);
        }
        return new OntologyRelease(releaseId, releaseDigest, projectId, projectDigest,
                resolvedOntology, source, bindingId, bindingRevision, scopeType, scopeKey,
                contractVersion);
    }

    private static String normalizeOntologyDigest(String digest) {
        if (digest == null) {
            return null;
        }
        if (SHA256.matcher(digest).matches()) {
            return digest;
        }
        if (PREFIXED_SHA256.matcher(digest).matches()) {
            return digest.substring("sha256:".length());
        }
        throw new IllegalStateException(
                "Syntology binding resolution response has invalid ontology release digest evidence");
    }

    private static String normalizeProjectDigest(String digest) {
        if (digest == null) {
            return null;
        }
        if (PREFIXED_SHA256.matcher(digest).matches()) {
            return digest;
        }
        if (SHA256.matcher(digest).matches()) {
            return "sha256:" + digest;
        }
        throw new IllegalStateException(
                "Syntology binding resolution response has invalid project release digest evidence");
    }

    private static Long longValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            throw new IllegalStateException(
                    "Syntology binding resolution response has invalid binding revision");
        }
    }

    private static String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
