package org.synanton.synflux.extraction.capture;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import org.synanton.synflux.config.ExtractionEngineProperties;

/**
 * Structural enablement gate for diagnostic extraction capture (#830).
 *
 * <p>Tenant-data-capable scopes are refused by application code until all required governance
 * controls (encryption/KMS, authorization, read/export/replay/disposition audit, and scheduled
 * retention) are implemented and verified. The required-controls state is a code constant, not
 * a configuration property, so an environment override cannot bypass it.</p>
 *
 * <p>Only an explicit synthetic-only capture policy in an isolated development/local scope is
 * permitted. Unknown environments and unknown data classifications fail closed.</p>
 */
public final class CaptureGovernanceGate {

    /**
     * Not implemented/verified yet. Change only in the PR that lands and verifies KMS,
     * authorization, audit, and scheduled retention controls.
     */
    static final boolean REQUIRED_CONTROLS_VERIFIED = false;

    public enum EnvironmentClass {
        PRODUCTION,
        STAGING,
        SHARED_DEV,
        CI,
        DEVELOPMENT,
        UNKNOWN
    }

    public enum DataClassification {
        SYNTHETIC,
        TENANT_DATA,
        DEVELOPER_ONLY,
        UNKNOWN
    }

    public record Decision(
        boolean requested,
        boolean allowed,
        Path capturePath,
        EnvironmentClass environment,
        DataClassification dataClassification,
        String reason
    ) {
        public Decision {
            environment = Objects.requireNonNull(environment, "environment");
            dataClassification = Objects.requireNonNull(dataClassification, "dataClassification");
            reason = reason == null ? "" : reason;
        }

        public static Decision inactive(String reason, EnvironmentClass environment,
                                        DataClassification dataClassification) {
            return new Decision(false, false, null, environment, dataClassification, reason);
        }
    }

    private CaptureGovernanceGate() {
    }

    public static Decision evaluate(ExtractionEngineProperties properties) {
        Objects.requireNonNull(properties, "properties");
        EnvironmentClass environment = classifyEnvironment(properties.captureEnvironment());
        DataClassification dataClass = classifyData(properties.captureDataClassification());
        if (!Boolean.TRUE.equals(properties.captureEnabled())) {
            return Decision.inactive("capture is disabled by default",
                environment, dataClass);
        }
        if (properties.captureDir() == null || properties.captureDir().isBlank()) {
            return Decision.inactive("capture path is not configured; capture remains inactive",
                environment, dataClass);
        }
        if (environment == EnvironmentClass.DEVELOPMENT
                && dataClass == DataClassification.SYNTHETIC) {
            return new Decision(true, true, Path.of(properties.captureDir()), environment,
                dataClass, "explicit synthetic-only isolated development capture policy");
        }
        if (!REQUIRED_CONTROLS_VERIFIED) {
            return new Decision(true, false, null, environment, dataClass,
                "capture disabled: environment=" + environment
                    + " dataClassification=" + dataClass
                    + "; tenant-data-capable scopes require verified governance controls "
                    + "(encryption/KMS, authorization, audit, scheduled retention)");
        }
        return new Decision(true, false, null, environment, dataClass,
            "capture disabled: tenant-data-capable capture is not enabled by policy");
    }

    /** Returns the permitted capture path when enabled, null when inactive, and throws when refused. */
    public static Path requireCapturePath(ExtractionEngineProperties properties) {
        Decision decision = evaluate(properties);
        if (!decision.requested()) {
            return null;
        }
        if (!decision.allowed()) {
            throw new IllegalStateException(decision.reason());
        }
        return decision.capturePath();
    }

    public static EnvironmentClass classifyEnvironment(String raw) {
        if (raw == null || raw.isBlank()) {
            return EnvironmentClass.UNKNOWN;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT)
            .replace('_', '-').replace(' ', '-');
        return switch (normalized) {
            case "production", "prod", "prd", "live" -> EnvironmentClass.PRODUCTION;
            case "staging", "stage", "preprod", "pre-production", "pre-production-shared"
                -> EnvironmentClass.STAGING;
            case "shared-dev", "dev-shared", "shared-development", "development-shared",
                 "shared", "shared-dev-environment", "shared-dev-env"
                -> EnvironmentClass.SHARED_DEV;
            case "ci", "ci-environment", "github", "github-actions", "github-actions-ci",
                 "continuous-integration", "ephemeral-ci"
                -> EnvironmentClass.CI;
            case "development", "dev", "local", "local-dev", "local-development",
                 "developer", "isolated-dev"
                -> EnvironmentClass.DEVELOPMENT;
            default -> EnvironmentClass.UNKNOWN;
        };
    }

    public static DataClassification classifyData(String raw) {
        if (raw == null || raw.isBlank()) {
            return DataClassification.UNKNOWN;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT)
            .replace('_', '-').replace(' ', '-');
        return switch (normalized) {
            case "synthetic", "synthetic-only", "synthetic-only-data", "synthetic-fixture"
                -> DataClassification.SYNTHETIC;
            case "tenant", "tenant-data", "tenant-data-capable", "customer-data",
                 "production-data"
                -> DataClassification.TENANT_DATA;
            case "developer-only", "developer-data", "developer-owned"
                -> DataClassification.DEVELOPER_ONLY;
            default -> DataClassification.UNKNOWN;
        };
    }
}
