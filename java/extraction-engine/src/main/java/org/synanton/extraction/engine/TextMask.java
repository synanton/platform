package org.synanton.extraction.engine;

/** A structural region (heading/title/table) that a configured lexical profile may exclude. */
public record TextMask(int start, int end, String reason) {
    public static final String HEADING = "HEADING";
    public static final String TABLE = "TABLE";

    public TextMask {
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("invalid mask range: " + start + ".." + end);
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("mask reason must not be blank");
        }
    }
}
