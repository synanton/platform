package org.synanton.extraction.engine;

import java.util.List;

/** A unit of text handed to an extraction engine (typically one chunk). */
public record TextSegment(
        String chunkId,
        String text,
        int charOffsetStart,
        List<TextMask> maskedRanges
) {
    public TextSegment {
        maskedRanges = maskedRanges == null ? List.of() : List.copyOf(maskedRanges);
    }

    public TextSegment(String chunkId, String text, int charOffsetStart) {
        this(chunkId, text, charOffsetStart, List.of());
    }
}
