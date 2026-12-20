package org.synanton.synflux.experiment;

import org.synanton.synflux.domain.ChunkedDocument;
import org.synanton.synflux.domain.SemanticChunk;

import java.util.ArrayList;
import java.util.List;

/** Stable JSON projection of observed chunks used as stage evidence and evaluator input. */
public final class ChunkArtifactCodec {

    private ChunkArtifactCodec() {
    }

    public record ChunkArtifact(
            String chunkId,
            int ordinal,
            String type,
            String sectionPath,
            String heading,
            int headingLevel,
            int documentOffsetStart,
            int documentOffsetEnd,
            int tokenCount,
            boolean partialSection,
            String chunkSha256,
            String content
    ) {
    }

    public static byte[] encode(ChunkedDocument document) {
        List<ChunkArtifact> artifacts = new ArrayList<>();
        for (SemanticChunk chunk : document.chunks()) {
            String sectionPath = chunk.sectionPath() == null || chunk.sectionPath().isEmpty()
                    ? "" : String.join(" > ", chunk.sectionPath());
            artifacts.add(new ChunkArtifact(
                    chunk.chunkId(), chunk.ordinal(),
                    chunk.type() == null ? "" : chunk.type().name(),
                    sectionPath,
                    chunk.heading() == null ? "" : chunk.heading(),
                    chunk.headingLevel(),
                    chunk.documentOffsetStart(),
                    chunk.documentOffsetEnd(),
                    chunk.tokenCount(),
                    chunk.isPartialSection(),
                    chunk.sha256(),
                    chunk.content() == null ? "" : chunk.content()));
        }
        return ExperimentJson.bytes(artifacts);
    }

    public static List<ChunkArtifact> decode(byte[] bytes) {
        try {
            return List.of(ExperimentJson.mapper().readValue(bytes, ChunkArtifact[].class));
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("cannot decode chunk artifact", e);
        }
    }
}
