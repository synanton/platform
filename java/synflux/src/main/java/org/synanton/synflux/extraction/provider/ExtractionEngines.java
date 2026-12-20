package org.synanton.synflux.extraction.provider;

import java.nio.file.Path;
import java.time.Duration;
import org.synanton.extraction.engine.regex.RegexLexicalProfile;
import org.synanton.extraction.engine.ExtractionEngineAdapter;
import org.synanton.extraction.engine.llm.LlmExtractionAdapter;
import org.synanton.extraction.engine.regex.RegexExtractorAdapter;
import org.synanton.synflux.config.ExtractionEngineProperties;
import org.synanton.synflux.extraction.capture.CaptureGovernanceGate;

/** Builds adapters from the canonical provider vocabulary. */
public final class ExtractionEngines {
    private ExtractionEngines() {
    }

    public static ExtractionEngineAdapter create(ExtractionProvider provider,
                                                 ExtractionEngineProperties properties) {
        return create(provider, properties, null);
    }

    public static ExtractionEngineAdapter create(ExtractionProvider provider,
                                                 ExtractionEngineProperties properties,
                                                 String lexicalProfilePath) {
        // Validate capture policy at adapter construction for every provider so capture cannot
        // be enabled in a disallowed scope even when the selected provider is regex.
        Path capturePath = CaptureGovernanceGate.requireCapturePath(properties);
        return switch (provider) {
            case REGEX -> lexicalProfilePath == null || lexicalProfilePath.isBlank()
                    ? new RegexExtractorAdapter()
                    : new RegexExtractorAdapter(RegexLexicalProfile.load(Path.of(lexicalProfilePath)));
            case LLM -> new LlmExtractionAdapter(
                    properties.endpoint() == null || properties.endpoint().isBlank()
                            ? "http://localhost:8000/v1"
                            : properties.endpoint(),
                    properties.model() == null || properties.model().isBlank()
                            ? "qwen3-extraction"
                            : properties.model(),
                    Duration.ofSeconds(properties.timeoutSeconds() == null
                            ? 120
                            : Math.max(1, properties.timeoutSeconds())),
                    properties.maxTokens() == null ? 2048 : Math.max(1, properties.maxTokens()),
                    capturePath);
        };
    }
}
