package org.synanton.synflux.extraction.capture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.synanton.synflux.config.ExtractionEngineProperties;
import org.synanton.synflux.extraction.provider.ExtractionEngines;
import org.synanton.synflux.extraction.provider.ExtractionProvider;

class CaptureGovernanceGateTest {

    private static ExtractionEngineProperties props(String captureDir, boolean enabled,
                                                    String environment, String dataClass) {
        return new ExtractionEngineProperties("llm", "http://localhost:8000/v1",
            "qwen3-extraction", 120, 2048, captureDir, enabled, environment, dataClass);
    }

    @Test
    void disabledOrPathlessCaptureIsInactiveInEveryScope() {
        for (String environment : List.of("production", "staging", "shared-dev", "ci", "")) {
            assertThat(CaptureGovernanceGate.requireCapturePath(
                props("/tmp/capture", false, environment, "tenant-data"))).isNull();
            assertThat(CaptureGovernanceGate.requireCapturePath(
                props("", true, environment, "tenant-data"))).isNull();
        }
    }

    @Test
    void allowsOnlyExplicitSyntheticIsolatedDevelopmentPolicy() {
        for (String environment : List.of("development", "dev", "local", " isolated-dev ")) {
            for (String dataClass : List.of("synthetic", "SYNTHETIC-ONLY", "synthetic_only_data")) {
                CaptureGovernanceGate.Decision decision =
                    CaptureGovernanceGate.evaluate(props("/tmp/capture", true, environment, dataClass));
                assertThat(decision.requested()).isTrue();
                assertThat(decision.allowed()).as(environment + "/" + dataClass).isTrue();
                assertThat(decision.environment())
                    .isEqualTo(CaptureGovernanceGate.EnvironmentClass.DEVELOPMENT);
                assertThat(decision.dataClassification())
                    .isEqualTo(CaptureGovernanceGate.DataClassification.SYNTHETIC);
                assertThat(CaptureGovernanceGate.requireCapturePath(
                    props("/tmp/capture", true, environment, dataClass)))
                    .isEqualTo(Path.of("/tmp/capture"));
            }
        }
    }

    @Test
    void refusesProductionStagingSharedDevCiAndUnknownScopes() {
        List<String> deniedEnvironments = List.of(
            "production", "prod", "prd", "staging", "stage", "preprod",
            "shared-dev", "dev-shared", "shared", "ci", "github-actions", "unknown-env", "");
        for (String environment : deniedEnvironments) {
            ExtractionEngineProperties properties =
                props("/tmp/capture", true, environment, "synthetic");
            CaptureGovernanceGate.Decision decision = CaptureGovernanceGate.evaluate(properties);
            assertThat(decision.requested()).as(environment).isTrue();
            assertThat(decision.allowed()).as(environment).isFalse();
            assertThatThrownBy(() -> CaptureGovernanceGate.requireCapturePath(properties))
                .as(environment)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("capture disabled");
        }
    }

    @Test
    void refusesTenantDataDeveloperOnlyAndUnknownClassificationsEvenInDev() {
        for (String dataClass : List.of("tenant-data", "tenant_data_capable", "customer-data",
                "developer-only", "developer_collected", "unknown", "")) {
            ExtractionEngineProperties properties =
                props("/tmp/capture", true, "development", dataClass);
            CaptureGovernanceGate.Decision decision = CaptureGovernanceGate.evaluate(properties);
            assertThat(decision.allowed()).as(dataClass).isFalse();
            assertThatThrownBy(() -> CaptureGovernanceGate.requireCapturePath(properties))
                .as(dataClass)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("capture disabled");
        }
    }

    @Test
    void gateCannotBeOverriddenByProviderOrPeripheralConfiguration() {
        // Disallowed scope stays refused regardless of provider/config values.
        ExtractionEngineProperties productionWithSynthetic =
            props("/tmp/capture", true, "production", "synthetic");
        assertThatThrownBy(() -> ExtractionEngines.create(
            ExtractionProvider.REGEX, productionWithSynthetic))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("PRODUCTION");
        assertThatThrownBy(() -> ExtractionEngines.create(
            ExtractionProvider.LLM, productionWithSynthetic))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("PRODUCTION");

        ExtractionEngineProperties devWithTenantData =
            props("/tmp/capture", true, "development", "tenant-data");
        assertThatThrownBy(() -> ExtractionEngines.create(
            ExtractionProvider.LLM, devWithTenantData))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("TENANT_DATA");
    }
}
