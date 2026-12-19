package org.synanton.syntology;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MigrationParityTest {

    @Test
    void ontologyBindingV12MigrationIsIdenticalAcrossDeploymentAndTestPaths() throws IOException {
        List<String> paths = List.of(
                "db/migration/V12__ontology_bindings.sql",
                "db/syntology-migration/V12__ontology_bindings.sql",
                "db/migration-h2/V12__ontology_bindings.sql");
        String production = read(paths.get(0));
        assertThat(read(paths.get(1))).isEqualTo(production);
        assertThat(read(paths.get(2))).isEqualTo(production);
    }

    private static String read(String path) throws IOException {
        return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
    }
}
