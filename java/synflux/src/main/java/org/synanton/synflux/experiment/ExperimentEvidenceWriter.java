package org.synanton.synflux.experiment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Writes immutable experiment evidence without overwriting an existing run directory file. */
public final class ExperimentEvidenceWriter {

    private ExperimentEvidenceWriter() {
    }

    public static void write(Path outputDirectory, ExperimentRunManifest manifest) throws IOException {
        Files.createDirectories(outputDirectory);
        writeNew(outputDirectory.resolve("run-manifest.json"), ExperimentJson.prettyBytes(manifest));
        writeNew(outputDirectory.resolve("evaluation-report.json"),
                ExperimentJson.prettyBytes(manifest.observed().evaluation()));
    }

    private static void writeNew(Path path, byte[] bytes) throws IOException {
        Files.write(path, bytes, StandardOpenOption.CREATE_NEW);
    }
}
