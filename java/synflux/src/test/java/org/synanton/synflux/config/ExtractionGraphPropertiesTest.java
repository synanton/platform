package org.synanton.synflux.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class ExtractionGraphPropertiesTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(BindingConfiguration.class);

    @Test
    void bindsCanonicalRecordIncludingOptionalProjectRelease() {
        contextRunner.withPropertyValues(
                        "synflux.extraction-engine.graph.ontology-id=it-books",
                        "synflux.extraction-engine.graph.project-release-id=project-release-1")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    ExtractionGraphProperties properties = context.getBean(ExtractionGraphProperties.class);
                    assertThat(properties.ontologyIdOrDefault()).isEqualTo("it-books");
                    assertThat(properties.projectReleaseId()).isEqualTo("project-release-1");
                });
    }

    @Test
    void legacyFiveArgumentConstructorKeepsProjectBindingUnset() {
        ExtractionGraphProperties properties = new ExtractionGraphProperties(
                true, null, null, "active", null);

        assertThat(properties.projectReleaseId()).isNull();
        assertThat(properties.ontologyIdOrDefault()).isEqualTo("supply-chain");
    }

    @Configuration
    @EnableConfigurationProperties(ExtractionGraphProperties.class)
    static class BindingConfiguration {
    }
}
