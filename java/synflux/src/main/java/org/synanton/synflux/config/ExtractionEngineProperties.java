package org.synanton.synflux.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * RAKG extraction engine selection. {@code provider=regex} (default) keeps
 * ingestion working without the GPU plane; {@code provider=llm} calls the
 * OpenAI-compatible vLLM extraction endpoint.
 *
 * <p>Diagnostic capture requires a path, {@code captureEnabled=true}, an explicit
 * synthetic-only data classification, and an isolated development/local environment.
 * All tenant-data-capable and unknown scopes fail closed via
 * {@code CaptureGovernanceGate}; see D5 capture controls.
 */
@ConfigurationProperties(prefix = "synflux.extraction-engine")
public record ExtractionEngineProperties(
        String provider,
        String endpoint,
        String model,
        Integer timeoutSeconds,
        Integer maxTokens,
        String captureDir,
        Boolean captureEnabled,
        String captureEnvironment,
        String captureDataClassification) {
}
