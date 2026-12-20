package org.synanton.synflux.extraction.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.synanton.extraction.engine.ExtractionContext;
import org.synanton.extraction.engine.ExtractionResult;
import org.synanton.extraction.engine.PreEntity;
import org.synanton.extraction.engine.TextSegment;
import org.synanton.extraction.engine.llm.LlmExtractionAdapter;
import org.synanton.extraction.engine.regex.RegexExtractorAdapter;
import org.synanton.synflux.config.ExtractionEngineProperties;

class ExtractionAdapterFactoryTest {

    private static final String PROFILE_JSON = """
            {
              "schema_version": "v6a-next-extraction-profile-v1",
              "profile_id": "v6a-next-deterministic-v1",
              "revision": 1,
              "mask_structural_heading_lines": true,
              "mask_table_chunks": true,
              "sentence_subject_phrases": true,
              "cue_coordinated_phrases": true,
              "propagate_emphasis_terms": true
            }
            """;

    @TempDir
    Path tempDir;

    private static ExtractionEngineProperties props(String provider) {
        return new ExtractionEngineProperties(provider, "http://localhost:8000/v1",
                "qwen3-extraction", 120, null, null, false, null, null);
    }

    private static ExtractionAdapterFactory factory(String defaultProvider,
                                                    Map<String, String> overrides) {
        ProviderConfigRepository repo = mock(ProviderConfigRepository.class);
        when(repo.findByTenant(org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(invocation -> Optional.ofNullable(
                        overrides.get(invocation.getArgument(0, String.class))));
        return new ExtractionAdapterFactory(repo, props(defaultProvider));
    }

    private static ExtractionAdapterFactory factoryWithProfile(String defaultProvider,
                                                                Map<String, String> overrides,
                                                                String profilePath) {
        ProviderConfigRepository repo = mock(ProviderConfigRepository.class);
        when(repo.findByTenant(org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(invocation -> Optional.ofNullable(
                        overrides.get(invocation.getArgument(0, String.class))));
        return new ExtractionAdapterFactory(repo, props(defaultProvider), profilePath);
    }

    private static ExtractionResult extract(RegexExtractorAdapter adapter) {
        return adapter.extract(new TextSegment("chunk-profile", "Message passing is a protocol.", 0),
                new ExtractionContext("tenant-profile", "doc-profile", Set.of()));
    }

    @Test
    void tenantOverrideWinsAndVllmAliasesToLlm() {
        ExtractionAdapterFactory factory = factory("regex",
                Map.of("eval-llm", "vllm", "eval-regex", "regex"));

        ResolvedExtractionAdapter llm = factory.forTenant("eval-llm");
        assertThat(llm.adapter()).isInstanceOf(LlmExtractionAdapter.class);
        assertThat(llm.provider()).isEqualTo(ExtractionProvider.LLM);
        assertThat(llm.provider().canonical()).isEqualTo("llm");
        assertThat(llm.providerSource()).isEqualTo("tenant-override");

        ResolvedExtractionAdapter regex = factory.forTenant("eval-regex");
        assertThat(regex.adapter()).isInstanceOf(RegexExtractorAdapter.class);
        assertThat(regex.provider()).isEqualTo(ExtractionProvider.REGEX);
        assertThat(regex.providerSource()).isEqualTo("tenant-override");
    }

    @Test
    void demoAndUnconfiguredTenantsUseEnvDefault() {
        ExtractionAdapterFactory factory = factory("regex", Map.of());

        assertThat(factory.forTenant("demo").adapter()).isInstanceOf(RegexExtractorAdapter.class);
        assertThat(factory.forTenant("demo").providerSource()).isEqualTo("env-default");
        assertThat(factory.forTenant("other").adapter()).isInstanceOf(RegexExtractorAdapter.class);
        assertThat(factory.forTenant("other").providerSource()).isEqualTo("env-default");
    }

    @Test
    void invalidTenantOverrideFailsClosed() {
        ExtractionAdapterFactory factory = factory("regex", Map.of("eval-bad", "garbage"));

        assertThatThrownBy(() -> factory.forTenant("eval-bad"))
                .isInstanceOf(ProviderConfigInvalidException.class)
                .hasMessageContaining("garbage");
    }

    @Test
    void invalidEnvDefaultFailsClosed() {
        ExtractionAdapterFactory factory = factory("Llm", Map.of());

        assertThatThrownBy(() -> factory.forTenant("demo"))
                .isInstanceOf(ProviderConfigInvalidException.class)
                .hasMessageContaining("Llm");
    }

    @Test
    void blankEnvDefaultUsesHardcodedRegex() {
        ExtractionAdapterFactory factory = factory(null, Map.of());

        ResolvedExtractionAdapter resolved = factory.forTenant("demo");
        assertThat(resolved.adapter()).isInstanceOf(RegexExtractorAdapter.class);
        assertThat(resolved.providerSource()).isEqualTo("hardcoded-default");
    }

    @Test
    void validOverrideWinsOverInvalidEnvDefault() {
        ExtractionAdapterFactory factory = factory("Llm", Map.of("eval-llm", "llm"));

        assertThat(factory.forTenant("eval-llm").adapter()).isInstanceOf(LlmExtractionAdapter.class);
        assertThat(factory.forTenant("eval-llm").providerSource()).isEqualTo("tenant-override");
    }

    @Test
    void configDeletionRevertsToEnvDefault() {
        ProviderConfigRepository repo = mock(ProviderConfigRepository.class);
        when(repo.findByTenant("eval-llm"))
                .thenReturn(Optional.of("llm"))
                .thenReturn(Optional.empty());
        ExtractionAdapterFactory factory = new ExtractionAdapterFactory(repo, props("regex"));

        assertThat(factory.forTenant("eval-llm").adapter()).isInstanceOf(LlmExtractionAdapter.class);
        ResolvedExtractionAdapter afterDelete = factory.forTenant("eval-llm");
        assertThat(afterDelete.adapter()).isInstanceOf(RegexExtractorAdapter.class);
        assertThat(afterDelete.providerSource()).isEqualTo("env-default");
    }


    @Test
    void configuredProfileIsLoadedThroughFactoryAndChangesExtraction() throws Exception {
        Path profile = tempDir.resolve("v6a-next-extraction-profile-v1.json");
        Files.writeString(profile, PROFILE_JSON);

        ExtractionAdapterFactory configuredFactory =
                factoryWithProfile("regex", Map.of(), profile.toString());
        RegexExtractorAdapter configured = (RegexExtractorAdapter)
                configuredFactory.forTenant("tenant-profile").adapter();
        assertThat(configured.profile().profileId()).isEqualTo("v6a-next-deterministic-v1");
        assertThat(configured.profile().revision()).isEqualTo(1);
        assertThat(extract(configured).preEntities())
                .extracting(PreEntity::surfaceForm)
                .contains("Message passing");

        ExtractionAdapterFactory legacyFactory = factory("regex", Map.of());
        RegexExtractorAdapter legacy = (RegexExtractorAdapter)
                legacyFactory.forTenant("tenant-profile").adapter();
        assertThat(legacy.profile()).isEqualTo(
                org.synanton.extraction.engine.regex.RegexLexicalProfile.LEGACY);
        assertThat(extract(legacy).preEntities())
                .extracting(PreEntity::surfaceForm)
                .doesNotContain("Message passing");
    }

    @Test
    void missingConfiguredProfileFailsClosedWithoutLegacyFallback() {
        ExtractionAdapterFactory factory = factoryWithProfile("regex", Map.of(),
                tempDir.resolve("missing-profile.json").toString());

        assertThatThrownBy(() -> factory.forTenant("tenant-profile"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot read lexical profile");
    }

    @Test
    void invalidConfiguredProfileFailsClosedWithoutLegacyFallback() throws Exception {
        Path profile = tempDir.resolve("invalid-profile.json");
        Files.writeString(profile, "{\"schema_version\":\"wrong\"}");
        ExtractionAdapterFactory factory = factoryWithProfile("regex", Map.of(), profile.toString());

        assertThatThrownBy(() -> factory.forTenant("tenant-profile"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unsupported lexical profile schema");
    }

    @Test
    void concurrentLookupsResolvePerTenantWithoutLeakage() throws Exception {
        ExtractionAdapterFactory factory = factory("regex",
                Map.of("tenanta", "regex", "tenantb", "llm", "tenantc", "vllm"));
        ExecutorService pool = Executors.newFixedThreadPool(10);
        try {
            List<Callable<String>> tasks = java.util.stream.IntStream.range(0, 30)
                    .mapToObj(i -> (Callable<String>) () -> {
                        String tenant = switch (i % 3) {
                            case 0 -> "tenanta";
                            case 1 -> "tenantb";
                            default -> "tenantc";
                        };
                        ResolvedExtractionAdapter r = factory.forTenant(tenant);
                        return tenant + "=" + r.provider().canonical();
                    })
                    .toList();
            for (Future<String> f : pool.invokeAll(tasks)) {
                String result = f.get();
                if (result.startsWith("tenanta=")) {
                    assertThat(result).isEqualTo("tenanta=regex");
                } else {
                    assertThat(result).isEqualTo(
                            result.substring(0, result.indexOf('=')) + "=llm");
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
