package org.synanton.extraction.engine.llm;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.synanton.extraction.engine.ExtractionContext;
import org.synanton.extraction.engine.capture.CaptureStore;
import org.synanton.extraction.engine.capture.FileSystemCaptureStore;
import org.synanton.extraction.engine.ExtractionEngineAdapter;
import org.synanton.extraction.engine.contract.CompiledExtractionContract;
import org.synanton.extraction.engine.contract.ExtractionSchemaArtifact;
import org.synanton.llm.CompletionRequest;
import org.synanton.llm.CompletionResponse;
import org.synanton.llm.LlmClient;
import org.synanton.llm.TenantAwareLlmClient;
import org.synanton.extraction.engine.ExtractionIntegrity;
import org.synanton.extraction.engine.ExtractionResult;
import org.synanton.extraction.engine.LlmProvenance;
import org.synanton.extraction.engine.LlmUsage;
import org.synanton.extraction.engine.PreEntity;
import org.synanton.extraction.engine.QuarantinedLine;
import org.synanton.extraction.engine.RelationCandidate;
import org.synanton.extraction.engine.TextSegment;
import org.synanton.extraction.engine.json.Json;
import org.synanton.extraction.engine.jsonl.JsonlFailureReason;
import org.synanton.extraction.engine.jsonl.JsonlLine;
import org.synanton.extraction.engine.jsonl.JsonlLineParser;
import org.synanton.extraction.engine.jsonl.JsonlParseResult;
import org.synanton.extraction.engine.jsonl.JsonlRejectedLine;
import org.synanton.extraction.engine.jsonl.JsonlWriter;
import org.synanton.extraction.engine.provenance.ExtractionCacheKey;
import org.synanton.extraction.engine.provenance.PromptDigest;

/**
 * RAKG Phase B adapter: calls an OpenAI-compatible vLLM endpoint and maps JSONL
 * records to the engine-neutral extraction contract.
 *
 * <p>Each line is parsed independently. A malformed line is quarantined with a
 * line number and reason code; valid neighbours still produce candidates. A
 * truncated final line is recoverable when earlier lines are valid. The legacy
 * monolithic object is accepted only as a compatibility fallback when no JSONL
 * line is accepted.
 *
 * <p>The model is not asked to be authoritative about character offsets. Each
 * returned surface form is anchored in the segment (the requested offset is only
 * a hint), so invalid counts, repeated mentions, and missing endpoints are
 * handled deterministically. Unanchorable forms (typically pronouns) are
 * quarantined; resolution remains downstream.
 *
 * <p>Prompt version: {@code prompts/extraction-v2.txt}. The module stays
 * JDK-only so the evaluator CLI can run with the main class output.
 */
public final class LlmExtractionAdapter implements ExtractionEngineAdapter {

    public static final String PROMPT_VERSION = "extraction-v2";
    private static final int DEFAULT_MAX_TOKENS = 2048;
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;
    private static final JsonlLineParser JSONL_PARSER = new JsonlLineParser();

    static final String DEFAULT_TYPES = String.join(", ",
            "Organization", "Supplier", "Customer", "Product", "Warehouse", "Order", "OrderLine",
            "Shipment", "InventoryItem", "Location", "Address", "Country", "City", "PurchaseOrder",
            "SalesOrder", "Carrier", "Contract", "Invoice", "Payment", "MaintenanceSystem",
            "Component", "Procedure", "Document", "Measurement", "Time", "Concept");

    static final String DEFAULT_PREDICATES = String.join(", ",
            "hasSupplier", "hasCustomer", "locatedIn", "containsProduct", "partOfOrder",
            "shipsVia", "fulfillsOrder", "tested_every", "replaced_every", "records", "requires");

    private static final Set<String> ALLOWED_PREDICATES = Set.of(DEFAULT_PREDICATES.split(",\\s*"));

    static final String RELATION_CONTRACT = """
            Product --hasSupplier--> Supplier
            Order --hasCustomer--> Customer
            Warehouse --locatedIn--> Location
            OrderLine --containsProduct--> Product
            OrderLine --partOfOrder--> Order
            Shipment --shipsVia--> Carrier
            Shipment --fulfillsOrder--> Order
            Component --tested_every--> Time
            Component --replaced_every--> Time
            Concept --records--> Measurement
            MaintenanceSystem --requires--> Component
            """.strip();

    private final HttpClient client;
    private final String endpoint;
    private final LlmClient llmClient;
    private final CompiledExtractionContract contract;
    private final ExtractionSchemaArtifact schemaArtifact;
    private final String model;
    private final Duration timeout;
    private final int maxTokens;
    /**
     * Shared diagnostic capture directory. This is process-wide, not
     * tenant-scoped; it is disabled by default and must not be enabled in
     * production without extending the D5 tenant-isolation/retention controls.
     */
    private final CaptureStore captureStore;
    private final String promptVersion;
    private final String promptTemplate;

    public LlmExtractionAdapter(String endpoint, String model) {
        this(endpoint, model, Duration.ofSeconds(120), DEFAULT_MAX_TOKENS, null);
    }

    public LlmExtractionAdapter(String endpoint, String model, Duration timeout) {
        this(endpoint, model, timeout, DEFAULT_MAX_TOKENS, null);
    }

    public LlmExtractionAdapter(String endpoint, String model, Duration timeout, int maxTokens) {
        this(endpoint, model, timeout, maxTokens, null);
    }

    public LlmExtractionAdapter(String endpoint, String model, Duration timeout, int maxTokens,
                                Path captureDir) {
        this(HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(Duration.ofSeconds(10)).build(),
                endpoint, model, timeout, maxTokens, captureDir);
    }

    public LlmExtractionAdapter(String endpoint, String model, Duration timeout, int maxTokens,
                                Path captureDir, String promptVersion) {
        this(HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(Duration.ofSeconds(10)).build(),
                endpoint, model, timeout, maxTokens, captureDir, promptVersion);
    }

    public LlmExtractionAdapter(HttpClient client, String endpoint, String model, Duration timeout) {
        this(client, endpoint, model, timeout, DEFAULT_MAX_TOKENS, null);
    }

    public LlmExtractionAdapter(HttpClient client, String endpoint, String model,
                                Duration timeout, int maxTokens) {
        this(client, endpoint, model, timeout, maxTokens, null);
    }

    public LlmExtractionAdapter(HttpClient client, String endpoint, String model,
                                Duration timeout, int maxTokens, Path captureDir) {
        this(client, endpoint, model, timeout, maxTokens, captureDir, PROMPT_VERSION);
    }

    public LlmExtractionAdapter(HttpClient client, String endpoint, String model,
                                Duration timeout, int maxTokens, Path captureDir,
                                String promptVersion) {
        this(client, endpoint, model, timeout, maxTokens,
                captureDir == null ? null : new FileSystemCaptureStore(captureDir), promptVersion);
    }

    /**
     * Gateway-backed constructor. Completion is delegated to the supplied client (for example
     * {@code GpuPlaneSynthesisClient}); no direct HTTP endpoint is used.
     */
    public LlmExtractionAdapter(LlmClient llmClient, String model, int maxTokens,
                                CaptureStore captureStore, String promptVersion) {
        this(llmClient, model, maxTokens, captureStore, promptVersion,
                (CompiledExtractionContract) null);
    }

    public LlmExtractionAdapter(LlmClient llmClient, String model, int maxTokens,
                                CaptureStore captureStore, String promptVersion,
                                CompiledExtractionContract contract) {
        if (llmClient == null) {
            throw new IllegalArgumentException("LLM client is required");
        }
        this.client = null;
        this.endpoint = null;
        this.llmClient = llmClient;
        this.contract = contract;
        this.schemaArtifact = null;
        this.model = model == null || model.isBlank() ? "qwen3-extraction" : model;
        this.timeout = Duration.ofSeconds(120);
        this.maxTokens = Math.max(1, maxTokens);
        this.captureStore = captureStore;
        this.promptVersion = normalizePromptVersion(promptVersion);
        this.promptTemplate = loadPrompt(this.promptVersion);
    }

    /**
     * Gateway-backed constructor using a verified compiled schema artifact. The artifact is the
     * only vocabulary source for this adapter; no unversioned fallback is available on this path.
     */
    public LlmExtractionAdapter(LlmClient llmClient, String model, int maxTokens,
                                CaptureStore captureStore, String promptVersion,
                                ExtractionSchemaArtifact schemaArtifact) {
        if (llmClient == null) {
            throw new IllegalArgumentException("LLM client is required");
        }
        if (schemaArtifact == null) {
            throw new IllegalArgumentException("compiled schema artifact is required");
        }
        this.client = null;
        this.endpoint = null;
        this.llmClient = llmClient;
        this.contract = null;
        this.schemaArtifact = schemaArtifact;
        this.model = model == null || model.isBlank() ? "qwen3-extraction" : model;
        this.timeout = Duration.ofSeconds(120);
        this.maxTokens = Math.max(1, maxTokens);
        this.captureStore = captureStore;
        this.promptVersion = normalizePromptVersion(promptVersion);
        this.promptTemplate = loadPrompt(this.promptVersion);
    }

    public LlmExtractionAdapter(HttpClient client, String endpoint, String model,
                                Duration timeout, int maxTokens, CaptureStore captureStore,
                                String promptVersion) {
        if (endpoint == null || endpoint.isBlank()) {
            throw new IllegalArgumentException("LLM extraction endpoint is required");
        }
        this.client = client;
        this.endpoint = endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint;
        this.llmClient = null;
        this.contract = null;
        this.schemaArtifact = null;
        this.model = model == null || model.isBlank() ? "qwen3-extraction" : model;
        this.timeout = timeout == null ? Duration.ofSeconds(120) : timeout;
        this.maxTokens = Math.max(1, maxTokens);
        this.captureStore = captureStore;
        this.promptVersion = normalizePromptVersion(promptVersion);
        this.promptTemplate = loadPrompt(this.promptVersion);
    }

    public String promptVersion() {
        return promptVersion;
    }

    /** The diagnostic capture directory, or empty when capture is disabled. */
    public Optional<Path> captureDirectory() {
        return captureStore == null ? Optional.empty() : captureStore.root();
    }

    @Override
    public java.util.Optional<ExtractionCacheKey> cacheKey(TextSegment segment,
                                                           ExtractionContext context) {
        if (segment.text() == null || segment.text().isBlank()
                || context.sourceVersionId() == null) {
            return java.util.Optional.empty();
        }
        UUID sourceVersion;
        try {
            sourceVersion = UUID.fromString(context.sourceVersionId());
        } catch (IllegalArgumentException e) {
            return java.util.Optional.empty();
        }
        String compiled = buildPrompt(context);
        return java.util.Optional.of(ExtractionCacheKey.forRequest(
                context.tenantId(), sourceVersion, segment.text(),
                PromptDigest.digest(compiled), schemaDigest(), model, null, 0.0, 1.0, null));
    }

    @Override
    public ExtractionResult extract(TextSegment segment, ExtractionContext context) {
        String text = segment.text() == null ? "" : segment.text();
        if (text.isBlank()) {
            return ExtractionResult.empty();
        }
        int base = segment.charOffsetStart();
        String compiledPrompt = buildPrompt(context);
        String compiledDigest = PromptDigest.digest(compiledPrompt);
        String renderedDigest = PromptDigest.verify(compiledPrompt, compiledPrompt);
        LlmCallResult call = call(compiledPrompt, text, context.tenantId());
        if (llmClient != null) {
            if (call.usage().isIncomplete()) {
                throw new LlmIncompleteOutputException(call.usage(), call.rawBody().length(),
                    sha256(call.rawBody()));
            }
            if (!call.usage().isSuccessful()) {
                throw new LlmNonSuccessCompletionException(call.usage(), sha256(call.rawBody()));
            }
        }
        LlmProvenance provenance = new LlmProvenance(
                PROMPT_VERSION, compiledDigest, renderedDigest, schemaVersion(), schemaDigest(),
                call.usage().finishReason(), call.requestId(), call.executionId());
        String content = call.content();
        JsonlParseResult parsed = JSONL_PARSER.parse(content, call.usage().finishReason());

        if (!parsed.hasAccepted() && parsed.rejected().isEmpty()) {
            if (call.usage().isIncomplete()) {
                throwIncompleteOrParseFailure(call, new IllegalArgumentException("empty JSONL response"));
            }
            // The prompt allows an empty response when there are no facts.
            return new ExtractionResult(List.of(), List.of(), call.usage(), List.of(),
                    ExtractionIntegrity.CLEAN, provenance);
        }
        if (!parsed.hasAccepted() && looksLikeLegacyObject(content)) {
            return parseLegacyObject(segment, context, call, content, provenance);
        }
        if (!parsed.hasAccepted()) {
            RuntimeException failure = new IllegalArgumentException(
                    "no valid JSONL records: " + summarizeRejections(parsed.rejected()));
            captureParseFailure(segment, context, call, content, null, failure);
            throwIncompleteOrParseFailure(call, failure);
        }

        List<PreEntity> entities = new ArrayList<>();
        Map<String, PreEntity> bySurface = new LinkedHashMap<>();
        Set<String> spans = new LinkedHashSet<>();
        List<RelationCandidate> relations = new ArrayList<>();
        Set<String> relationKeys = new LinkedHashSet<>();
        List<QuarantinedLine> quarantined = new ArrayList<>();
        for (JsonlRejectedLine rejected : parsed.rejected()) {
            quarantined.add(new QuarantinedLine(rejected.lineNumber(), rejected.raw(),
                    rejected.reason().name(), rejected.detail(),
                    rejected.reason().category().name()));
        }
        for (JsonlLine line : parsed.accepted()) {
            Map<String, Object> item = line.value();
            String kind = Json.string(item, "type", "");
            if ("entity".equals(kind)) {
                mapEntity(item, line.lineNumber(), line.raw(), segment, context, text, base,
                        entities, bySurface, spans, quarantined);
            } else if ("relation".equals(kind)) {
                mapRelation(item, line.lineNumber(), line.raw(), segment, text, base,
                        entities, bySurface, spans, relations, relationKeys, quarantined);
            }
        }
        if (!quarantined.isEmpty()) {
            captureQuarantine(segment, context, call, quarantined);
        }
        ExtractionIntegrity integrity = integrity(quarantined);
        if (call.usage().isIncomplete() && integrity == ExtractionIntegrity.CLEAN) {
            integrity = ExtractionIntegrity.TRUNCATED;
        }
        return new ExtractionResult(List.copyOf(entities), List.copyOf(relations), call.usage(),
                List.copyOf(quarantined), integrity, provenance);
    }

    private static ExtractionIntegrity integrity(List<QuarantinedLine> quarantined) {
        boolean truncated = false;
        boolean corrupted = false;
        for (QuarantinedLine line : quarantined) {
            if (!"STRUCTURAL".equals(line.category())) {
                continue;
            }
            if ("TRUNCATED".equals(line.reasonCode())) {
                truncated = true;
            } else {
                corrupted = true;
            }
        }
        if (corrupted) {
            return ExtractionIntegrity.CORRUPTED;
        }
        return truncated ? ExtractionIntegrity.TRUNCATED : ExtractionIntegrity.CLEAN;
    }

    private void mapEntity(Map<String, Object> item, int lineNumber, String raw,
                           TextSegment segment, ExtractionContext context, String text, int base,
                           List<PreEntity> entities, Map<String, PreEntity> bySurface,
                           Set<String> spans, List<QuarantinedLine> quarantined) {
        String surface = Json.string(item, "surfaceForm", "").strip();
        if (surface.isEmpty()) {
            quarantine(quarantined, lineNumber, raw, JsonlFailureReason.EMPTY_FIELD, "surfaceForm is blank");
            return;
        }
        int hint = Json.integer(item, "charStart", -1);
        int local = locate(text, surface, hint);
        if (local < 0) {
            quarantine(quarantined, lineNumber, raw, JsonlFailureReason.UNANCHORED, surface);
            return;
        }
        surface = text.substring(local, local + surface.length());
        int start = base + local;
        int end = start + surface.length();
        if (!spans.add(start + ":" + end)) {
            quarantine(quarantined, lineNumber, raw, JsonlFailureReason.DUPLICATE, surface);
            return;
        }
        String type = Json.string(item, "proposedType", "Concept").strip();
        if (type.isEmpty()) {
            type = "Concept";
        }
        java.util.Set<String> allowedEntityTypes;
        if (schemaArtifact != null) {
            allowedEntityTypes = schemaArtifact.entityTypes();
        } else if (contract != null) {
            allowedEntityTypes = contract.entityIds();
        } else {
            allowedEntityTypes = context.allowedEntityTypes();
        }
        if (!allowedEntityTypes.isEmpty() && !allowedEntityTypes.contains(type)) {
            quarantine(quarantined, lineNumber, raw, JsonlFailureReason.UNKNOWN_ENTITY_TYPE, type);
            return;
        }
        addEntity(entities, bySurface, segment, text, surface, type, start, end, local);
    }

    private void mapRelation(Map<String, Object> item, int lineNumber, String raw,
                             TextSegment segment, String text, int base,
                             List<PreEntity> entities, Map<String, PreEntity> bySurface,
                             Set<String> spans, List<RelationCandidate> relations,
                             Set<String> relationKeys, List<QuarantinedLine> quarantined) {
        String subjectForm = Json.string(item, "subjectForm", "").strip();
        String objectForm = Json.string(item, "objectForm", "").strip();
        String quote = Json.string(item, "evidenceQuote", "").strip();
        String rawPredicate = Json.string(item, "predicate", "").strip();
        if (subjectForm.isEmpty() || objectForm.isEmpty()) {
            quarantine(quarantined, lineNumber, raw, JsonlFailureReason.EMPTY_FIELD, "missing endpoint");
            return;
        }
        CompiledExtractionContract.RelationType definition = null;
        ExtractionSchemaArtifact.PropertyDefinition schemaDefinition = null;
        if (schemaArtifact != null) {
            schemaDefinition = schemaArtifact.properties().get(rawPredicate);
            if (schemaDefinition == null || !"object".equals(schemaDefinition.kind())) {
                quarantine(quarantined, lineNumber, raw,
                    JsonlFailureReason.UNKNOWN_PREDICATE, rawPredicate);
                return;
            }
        } else if (contract != null) {
            definition = contract.relations().stream()
                .filter(r -> r.id().equalsIgnoreCase(rawPredicate))
                .findFirst().orElse(null);
            if (definition == null) {
                quarantine(quarantined, lineNumber, raw,
                    JsonlFailureReason.UNKNOWN_PREDICATE, rawPredicate);
                return;
            }
        } else if (!ALLOWED_PREDICATES.contains(rawPredicate)) {
            quarantine(quarantined, lineNumber, raw, JsonlFailureReason.UNKNOWN_PREDICATE, rawPredicate);
            return;
        }
        String predicate = schemaDefinition != null
            ? schemaDefinition.id()
            : definition == null ? normalizePredicate(rawPredicate) : definition.id();
        if (subjectForm.equalsIgnoreCase(objectForm)) {
            quarantine(quarantined, lineNumber, raw, JsonlFailureReason.SELF_RELATION, subjectForm);
            return;
        }
        PreEntity subject = resolve(subjectForm, quote, text, base, segment,
                entities, bySurface, spans);
        PreEntity object = resolve(objectForm, quote, text, base, segment,
                entities, bySurface, spans);
        if (subject == null || object == null) {
            quarantine(quarantined, lineNumber, raw, JsonlFailureReason.UNANCHORED,
                    subject == null ? subjectForm : objectForm);
            return;
        }
        if (subject.mentionId().equals(object.mentionId())) {
            quarantine(quarantined, lineNumber, raw, JsonlFailureReason.SELF_RELATION, subjectForm);
            return;
        }
        if (schemaDefinition != null
            && (!schemaDefinition.domain().contains(subject.proposedType())
                || !schemaDefinition.range().equals(object.proposedType()))) {
            quarantine(quarantined, lineNumber, raw, JsonlFailureReason.DOMAIN_RANGE,
                predicate + " " + subject.proposedType() + "->" + object.proposedType());
            return;
        }
        if (definition != null
            && (!definition.subjects().contains(subject.proposedType())
                || !definition.objects().contains(object.proposedType()))) {
            quarantine(quarantined, lineNumber, raw, JsonlFailureReason.DOMAIN_RANGE,
                predicate + " " + subject.proposedType() + "->" + object.proposedType());
            return;
        }
        int evidenceStart;
        int evidenceEnd;
        int quoteAt = quote.isEmpty() ? -1 : text.indexOf(quote);
        if (quoteAt >= 0) {
            evidenceStart = base + quoteAt;
            evidenceEnd = evidenceStart + quote.length();
        } else {
            evidenceStart = Math.min(subject.charStart(), object.charStart());
            evidenceEnd = Math.max(subject.charEnd(), object.charEnd());
        }
        String key = subject.mentionId() + "|" + predicate + "|" + object.mentionId()
                + "|" + evidenceStart + "|" + evidenceEnd;
        if (!relationKeys.add(key)) {
            quarantine(quarantined, lineNumber, raw, JsonlFailureReason.DUPLICATE, key);
            return;
        }
        relations.add(new RelationCandidate(subject.mentionId(), predicate, object.mentionId(),
                segment.chunkId(), evidenceStart, evidenceEnd));
    }

    private static void quarantine(List<QuarantinedLine> quarantined, int lineNumber, String raw,
                                   JsonlFailureReason reason, String detail) {
        quarantined.add(new QuarantinedLine(lineNumber, raw, reason.name(), detail,
                reason.category().name()));
    }

    private static boolean looksLikeLegacyObject(String content) {
        if (content == null) {
            return false;
        }
        boolean legacyKeys = content.contains("\"preEntities\"") && content.contains("\"relations\"");
        boolean jsonlShaped = content.contains("\"type\":\"entity\"")
                || content.contains("\"type\":\"relation\"");
        // Fallback is intentional only when the response is not JSONL-shaped but
        // carries both legacy top-level keys. A malformed legacy object still
        // reaches parseLegacyObject so its specific parse error is captured.
        return legacyKeys && !jsonlShaped;
    }

    private ExtractionResult parseLegacyObject(TextSegment segment, ExtractionContext context,
                                               LlmCallResult call, String content,
                                               LlmProvenance provenance) {
        String parserInput = null;
        Map<String, Object> raw;
        try {
            parserInput = Json.extractObject(content);
            raw = Json.parseObject(parserInput);
        } catch (RuntimeException parseFailure) {
            captureParseFailure(segment, context, call, content, parserInput, parseFailure);
            throwIncompleteOrParseFailure(call, parseFailure);
            return ExtractionResult.empty();
        }

        List<PreEntity> entities = new ArrayList<>();
        Map<String, PreEntity> bySurface = new LinkedHashMap<>();
        Set<String> spans = new LinkedHashSet<>();
        List<QuarantinedLine> quarantined = new ArrayList<>();
        for (Map<String, Object> item : Json.objectList(raw, "preEntities")) {
            mapEntity(item, 0, JsonlWriter.write(item), segment, context,
                    segment.text() == null ? "" : segment.text(), segment.charOffsetStart(),
                    entities, bySurface, spans, quarantined);
        }
        List<RelationCandidate> relations = new ArrayList<>();
        Set<String> relationKeys = new LinkedHashSet<>();
        for (Map<String, Object> item : Json.objectList(raw, "relations")) {
            mapRelation(item, 0, JsonlWriter.write(item), segment,
                    segment.text() == null ? "" : segment.text(), segment.charOffsetStart(),
                    entities, bySurface, spans, relations, relationKeys, quarantined);
        }
        if (!quarantined.isEmpty()) {
            captureQuarantine(segment, context, call, quarantined);
        }
        ExtractionIntegrity integrity = integrity(quarantined);
        if (call.usage().isIncomplete() && integrity == ExtractionIntegrity.CLEAN) {
            integrity = ExtractionIntegrity.TRUNCATED;
        }
        return new ExtractionResult(List.copyOf(entities), List.copyOf(relations), call.usage(),
                List.copyOf(quarantined), integrity, provenance);
    }

    private void throwIncompleteOrParseFailure(LlmCallResult call, RuntimeException failure) {
        if (call.usage().isIncomplete()) {
            throw new LlmIncompleteOutputException(call.usage(), call.rawBody().length(),
                    sha256(call.rawBody()));
        }
        throw failure;
    }

    private static String summarizeRejections(List<JsonlRejectedLine> rejected) {
        if (rejected.isEmpty()) {
            return "no records";
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < Math.min(3, rejected.size()); i++) {
            JsonlRejectedLine line = rejected.get(i);
            if (i > 0) {
                out.append(", ");
            }
            out.append("line ").append(line.lineNumber()).append(' ').append(line.reason());
        }
        if (rejected.size() > 3) {
            out.append(", …");
        }
        return out.toString();
    }


    private PreEntity resolve(String surface, String quote, String text, int base, TextSegment segment,
                              List<PreEntity> entities, Map<String, PreEntity> bySurface,
                              Set<String> spans) {
        PreEntity existing = bySurface.get(surface.toLowerCase(Locale.ROOT));
        if (existing != null) {
            return existing;
        }
        int local = -1;
        if (!quote.isEmpty()) {
            int quoteAt = text.indexOf(quote);
            if (quoteAt >= 0) {
                int inside = text.indexOf(surface, quoteAt);
                if (inside >= 0 && inside < quoteAt + quote.length()) {
                    local = inside;
                }
            }
        }
        if (local < 0) {
            local = locate(text, surface, -1);
        }
        if (local < 0) {
            return null;
        }
        surface = text.substring(local, local + surface.length());
        return addEntity(entities, bySurface, segment, text, surface, "UNKNOWN",
                base + local, base + local + surface.length(), local);
    }

    private PreEntity addEntity(List<PreEntity> entities, Map<String, PreEntity> bySurface,
                                TextSegment segment, String text, String surface, String type,
                                int start, int end, int local) {
        String mentionId = UUID.nameUUIDFromBytes(
                (segment.chunkId() + "|" + start + "|" + end).getBytes(StandardCharsets.UTF_8)).toString();
        PreEntity entity = new PreEntity(mentionId, surface, type, start, end,
                sentenceContaining(text, local));
        entities.add(entity);
        bySurface.putIfAbsent(surface.toLowerCase(Locale.ROOT), entity);
        return entity;
    }

    private static int locate(String text, String surface, int hint) {
        if (surface == null || surface.isEmpty()) {
            return -1;
        }
        if (hint >= 0 && hint + surface.length() <= text.length()
                && text.regionMatches(hint, surface, 0, surface.length())) {
            return hint;
        }
        List<Integer> occurrences = occurrences(text, surface, false);
        if (occurrences.isEmpty()) {
            occurrences = occurrences(text, surface, true);
        }
        if (occurrences.isEmpty()) {
            return -1;
        }
        if (hint < 0) {
            return occurrences.get(0);
        }
        int target = hint;
        return occurrences.stream()
                .min(Comparator.comparingInt(index -> Math.abs(index - target)))
                .orElse(occurrences.get(0));
    }

    private static List<Integer> occurrences(String text, String surface, boolean ignoreCase) {
        String haystack = ignoreCase ? text.toLowerCase(Locale.ROOT) : text;
        String needle = ignoreCase ? surface.toLowerCase(Locale.ROOT) : surface;
        List<Integer> out = new ArrayList<>();
        int from = 0;
        while (from <= haystack.length() - needle.length()) {
            int index = haystack.indexOf(needle, from);
            if (index < 0) {
                break;
            }
            out.add(index);
            from = index + 1;
        }
        return out;
    }

    private LlmCallResult call(String prompt, String text, String tenantId) {
        if (llmClient != null) {
            CompletionRequest request = new CompletionRequest(
                model, prompt, "TEXT:\n" + text, 0.0, maxTokens);
            CompletionResponse response = TenantAwareLlmClient.complete(llmClient, request, tenantId);
            int promptTokens = response.promptTokens();
            int completionTokens = response.completionTokens();
            String finishReason = response.finishReason() == null || response.finishReason().isBlank()
                ? "unknown" : response.finishReason();
            LlmUsage usage = new LlmUsage(finishReason, promptTokens, completionTokens,
                promptTokens < 0 || completionTokens < 0 ? -1 : promptTokens + completionTokens);
            return new LlmCallResult(response.text(), usage, response.text(),
                response.requestId(), response.executionId());
        }
        String body = "{\"model\":" + Json.quote(model)
                + ",\"temperature\":0,\"max_tokens\":" + maxTokens
                + ",\"messages\":[{\"role\":\"system\",\"content\":" + Json.quote(prompt)
                + "},{\"role\":\"user\",\"content\":" + Json.quote("TEXT:\n" + text) + "}]}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(chatCompletionsUrl()))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<InputStream> response = client.send(request,
                    HttpResponse.BodyHandlers.ofInputStream());
            String responseBody;
            try (InputStream responseStream = response.body()) {
                responseBody = new String(readBounded(responseStream, MAX_RESPONSE_BYTES),
                        StandardCharsets.UTF_8);
            }
            if (response.statusCode() / 100 != 2) {
                throw new IllegalStateException("LLM extraction returned HTTP " + response.statusCode()
                        + ": " + truncate(responseBody));
            }
            Map<String, Object> envelope = Json.parseObject(responseBody);
            List<Map<String, Object>> choices = Json.objectList(envelope, "choices");
            if (choices.isEmpty()) {
                throw new IllegalStateException("LLM extraction response has no choices");
            }
            Map<String, Object> choice = choices.get(0);
            String finishReason = Json.string(choice, "finish_reason", "unknown");
            Map<String, Object> usage = Json.object(envelope, "usage");
            LlmUsage llmUsage = new LlmUsage(
                    finishReason,
                    Json.integer(usage, "prompt_tokens", -1),
                    Json.integer(usage, "completion_tokens", -1),
                    Json.integer(usage, "total_tokens", -1));
            String content = Json.string(Json.object(choice, "message"), "content", "");
            return new LlmCallResult(content, llmUsage, responseBody, null, null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("LLM extraction interrupted", e);
        } catch (IOException e) {
            throw new IllegalStateException("LLM extraction request failed: " + endpoint, e);
        }
    }

    private static byte[] readBounded(InputStream input, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) >= 0) {
            total += read;
            if (total > maxBytes) {
                throw new IllegalStateException(
                        "LLM extraction response exceeds " + maxBytes + " bytes");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                out.append(String.format("%02x", b));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private void captureQuarantine(TextSegment segment, ExtractionContext context,
                                   LlmCallResult call, List<QuarantinedLine> quarantined) {
        if (captureStore == null) {
            return;
        }
        try {
            captureStore.writeQuarantine(context, segment, call.usage(), quarantined);
        } catch (Exception ignored) {
            // Capture must never mask the extraction result.
        }
    }

    private void captureParseFailure(TextSegment segment, ExtractionContext context,
                                     LlmCallResult call, String content, String parserInput,
                                     RuntimeException failure) {
        if (captureStore == null) {
            return;
        }
        try {
            captureStore.writeParseFailure(context, segment, call.usage(), call.rawBody(),
                    content, parserInput, failure);
        } catch (Exception ignored) {
            // Capture must never mask the parser failure.
        }
    }

    private static StringBuilder appendField(StringBuilder json, String key, String value) {
        return json.append(Json.quote(key)).append(':')
                .append(value == null ? "null" : Json.quote(value));
    }

    private record LlmCallResult(String content, LlmUsage usage, String rawBody,
                                 String requestId, String executionId) {
    }

    private String chatCompletionsUrl() {
        return endpoint.endsWith("/v1")
                ? endpoint + "/chat/completions"
                : endpoint + "/v1/chat/completions";
    }

    private String buildPrompt(ExtractionContext context) {
        String types;
        String predicates;
        String relationContract;
        String contractContext;
        if (schemaArtifact != null) {
            types = schemaArtifact.allowedTypes();
            predicates = schemaArtifact.predicateIds();
            relationContract = relationContract(schemaArtifact);
            contractContext = "\n\nCompiled ontology schema:\n"
                + "releaseId=" + schemaArtifact.releaseId() + "\n"
                + "releaseDigest=" + schemaArtifact.releaseDigest() + "\n"
                + "compilerVersion=" + schemaArtifact.compilerVersion() + "\n"
                + "schemaFormatVersion=" + schemaArtifact.schemaFormatVersion() + "\n"
                + "schemaDigest=" + schemaArtifact.schemaDigest();
        } else if (contract != null) {
            types = contract.allowedTypes();
            predicates = contract.allowedPredicates();
            relationContract = contract.relationContract();
            contractContext = "\n\nCompiled ontology contract:\n"
                + "releaseId=" + contract.releaseId() + "\n"
                + "releaseDigest=" + contract.releaseDigest() + "\n"
                + "compilerVersion=" + contract.compilerVersion() + "\n"
                + "schemaVersion=" + contract.schemaVersion() + "\n"
                + "contractDigest=" + contract.contractDigest();
        } else {
            types = context != null && !context.allowedEntityTypes().isEmpty()
                    ? String.join(", ", context.allowedEntityTypes())
                    : DEFAULT_TYPES;
            predicates = DEFAULT_PREDICATES;
            relationContract = RELATION_CONTRACT;
            contractContext = "";
        }
        String prompt = promptTemplate.replace("{allowed_types}", types)
                .replace("{allowed_predicates}", predicates)
                .replace("{relation_contract}", relationContract);
        if (schemaArtifact != null) {
            prompt = prompt.replace(
                "Use Concept for a clearly named entity that does not fit another allowed type. ",
                "");
        }
        return prompt + contractContext;
    }

    private String schemaVersion() {
        return schemaArtifact == null ? null : schemaArtifact.schemaFormatVersion();
    }

    private String schemaDigest() {
        return schemaArtifact == null ? null : schemaArtifact.schemaDigest();
    }

    private static String relationContract(ExtractionSchemaArtifact schemaArtifact) {
        StringBuilder out = new StringBuilder();
        schemaArtifact.properties().values().stream()
            .filter(property -> "object".equals(property.kind()))
            .sorted(Comparator.comparing(ExtractionSchemaArtifact.PropertyDefinition::id))
            .forEach(property -> {
                List<String> domains = new ArrayList<>(property.domain());
                domains.sort(String::compareTo);
                for (String subject : domains) {
                    if (out.length() > 0) {
                        out.append('\n');
                    }
                    out.append(subject).append(" --").append(property.id())
                        .append("--> ").append(property.range());
                }
            });
        return out.toString();
    }

    private static String normalizePredicate(String predicate) {
        String normalized = predicate == null ? "" : predicate.strip().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        return normalized.isEmpty() ? "related_to" : normalized;
    }

    private static String sentenceContaining(String text, int offset) {
        int previous = text.lastIndexOf(". ", offset);
        int start = previous < 0 ? 0 : previous + 2;
        int end = text.indexOf(". ", offset);
        if (end < 0) {
            end = text.length();
        }
        return text.substring(start, Math.min(end + 1, text.length())).strip();
    }

    private static String truncate(String value) {
        if (value == null) {
            return "";
        }
        return value.length() <= 300 ? value : value.substring(0, 300) + "...";
    }

    private static String normalizePromptVersion(String version) {
        String value = version == null || version.isBlank() ? PROMPT_VERSION : version.strip();
        if (!value.matches("[a-z0-9-]+")) {
            throw new IllegalArgumentException("invalid prompt version: " + value);
        }
        return value;
    }

    private static String loadPrompt(String version) {
        String resource = "/prompts/" + version + ".txt";
        try (var stream = LlmExtractionAdapter.class.getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IllegalStateException("missing prompt resource: " + resource);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to load " + resource, e);
        }
    }
}
