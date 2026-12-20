package org.synanton.extraction.engine.regex;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.synanton.extraction.engine.ExtractionContext;
import org.synanton.extraction.engine.ExtractionEngineAdapter;
import org.synanton.extraction.engine.ExtractionResult;
import org.synanton.extraction.engine.PreEntity;
import org.synanton.extraction.engine.RelationCandidate;
import org.synanton.extraction.engine.TextMask;
import org.synanton.extraction.engine.TextSegment;

/**
 * Phase A baseline adapter: deterministic, auditable regex extraction. It is
 * deliberately generic (identifiers, metrics, quoted phrases, emphasized terms,
 * capitalized terms) and emits candidate mentions/relations only. Resolution
 * and validation are downstream. It is a deterministic control, not a semantic
 * parser: metadata/comments/headings are masked before lexical collection and
 * structural or metadata producers remain separate.
 */
public final class RegexExtractorAdapter implements ExtractionEngineAdapter {

    private static final Pattern IDENTIFIER = Pattern.compile(
            "\\b(?:ERR_[A-Z0-9_]+|[A-Z]{2,}[-_]\\d+[A-Za-z0-9-]*|v\\d+\\.\\d+(?:\\.\\d+)?"
                    + "|[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})\\b");
    private static final Pattern METRIC = Pattern.compile("\\b\\d+(?:\\.\\d+)?\\s?%");
    private static final Pattern QUOTED = Pattern.compile("\"([^\"\\n]{3,80})\"");
    private static final Pattern EMPHASIS = Pattern.compile(
            "\\*\\*([^*\\n]{2,80})\\*\\*|__([^_\\n]{2,80})__");
    private static final Pattern PAREN_ACRONYM = Pattern.compile("\\(([A-Z][A-Z0-9-]{1,15})\\)");
    private static final Pattern CAPITALIZED = Pattern.compile(
            "\\b[A-Z][A-Za-z0-9]*(?:[-'][A-Za-z0-9]+)*(?:[ \\t]+[A-Z][A-Za-z0-9]*(?:[-'][A-Za-z0-9]+)*)*\\b");
    private static final Pattern ALGORITHM_DEFINITION = Pattern.compile(
            "(?is)^\\s*(?:\\*\\*|__)?\\s+is\\s+(?:a|an)\\s+[^.!?]{0,40}\\balgorithm\\b");
    private static final Pattern TOKEN = Pattern.compile("\\S+");
    private static final Pattern SENTENCE = Pattern.compile("(?<=[.!?])\\s+");
    private static final Pattern COMMENT = Pattern.compile("(?s)<!--.*?-->");
    private static final Pattern MARKDOWN_HEADING = Pattern.compile("(?m)^[ \\t]*#{1,6}[ \\t]+.*$");
    private static final Pattern MARKDOWN_METADATA = Pattern.compile(
            "(?m)^[ \\t]*\\*\\*[^*\\n]+:\\*\\*.*$");
    private static final Pattern CUE = Pattern.compile(
            "(?i)\\b(requires|uses|has|includes|contains|is|are|performs|logs|verifies|replaces|records|"
                    + "signs|combines|implements|obeys|measures|computes|visits|seeks|matches|applied to|"
                    + "part of|discussed in|improves over)\\b");
    private static final Pattern SENTENCE_SUBJECT = Pattern.compile(
            "(?m)(^|[.!?][ \\t]+)([A-Z][A-Za-z0-9-]*(?:[ \\t]+[a-z][A-Za-z0-9-]*){1,2})"
                    + "[ \\t]+(?:is|are|was|were)\\b");
    private static final Pattern CUE_OBJECT = Pattern.compile(
            "(?i)\\b(?:uses|requires|includes|contains|combines|has)[ \\t]+"
                    + "([a-z][a-z0-9-]*(?:[ \\t]+[a-z][a-z0-9-]*)*?)"
                    + "[ \\t]*(?=to\\b|[.,;])");

    private static final Set<String> STOPWORDS = Set.of(
            "The", "This", "That", "These", "Those", "A", "An", "In", "On", "For", "With", "Only",
            "And", "But", "If", "It", "We", "You", "They", "Chapter", "Section", "Page", "Figure",
            "Table", "First", "Second", "Third", "Fourth", "Fifth", "Typical", "Most", "Why", "After",
            "Before", "Because", "Then", "When", "Where", "Which", "What", "How", "During", "Between",
            "Among", "Under", "Over", "Each", "Every", "Some", "Many", "Several", "Other", "Such",
            "More", "Less", "Not", "No", "Yes", "I", "He", "She", "His", "Her", "Its", "Their", "Our",
            "Your", "My", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten");

    private final RegexLexicalProfile profile;

    private record Candidate(int start, int end, String type) {}

    public RegexExtractorAdapter() {
        this(RegexLexicalProfile.LEGACY);
    }

    public RegexExtractorAdapter(RegexLexicalProfile profile) {
        this.profile = profile == null ? RegexLexicalProfile.LEGACY : profile;
    }

    public RegexLexicalProfile profile() {
        return profile;
    }

    @Override
    public ExtractionResult extract(TextSegment segment, ExtractionContext context) {
        String text = segment.text() == null ? "" : segment.text();
        String lexicalText = maskNonContent(text, segment.maskedRanges());
        int base = segment.charOffsetStart();

        Map<String, Candidate> unique = new LinkedHashMap<>();
        collect(IDENTIFIER, "Identifier", lexicalText, unique);
        collect(METRIC, "Metric", lexicalText, unique);
        collectQuoted(lexicalText, unique);
        List<int[]> suppressed = collectEmphasis(lexicalText, unique);
        collectProfilePhrases(lexicalText, unique, suppressed);
        collectCapitalized(lexicalText, unique, suppressed);

        List<PreEntity> entities = new ArrayList<>();
        Map<String, PreEntity> bySpan = new LinkedHashMap<>();
        for (Candidate candidate : unique.values()) {
            if (!context.allowedEntityTypes().isEmpty()
                    && !context.allowedEntityTypes().contains(candidate.type())) {
                continue;
            }
            String mentionId = UUID.nameUUIDFromBytes(
                    (segment.chunkId() + "|" + candidate.start() + "|" + candidate.end())
                            .getBytes(StandardCharsets.UTF_8)).toString();
            PreEntity entity = new PreEntity(
                    mentionId,
                    text.substring(candidate.start(), candidate.end()),
                    candidate.type(),
                    base + candidate.start(),
                    base + candidate.end(),
                    sentenceContaining(text, candidate.start()));
            entities.add(entity);
            bySpan.put(candidate.start() + ":" + candidate.end(), entity);
        }

        List<RelationCandidate> relations = relations(segment, text, base, new ArrayList<>(entities));
        return new ExtractionResult(entities, relations);
    }

    private String maskNonContent(String text, List<TextMask> structuralMasks) {
        char[] masked = text.toCharArray();
        mask(masked, text, COMMENT);
        mask(masked, text, MARKDOWN_HEADING);
        mask(masked, text, MARKDOWN_METADATA);
        for (TextMask range : structuralMasks) {
            if (TextMask.HEADING.equals(range.reason()) && profile.maskStructuralHeadingLines()
                    || TextMask.TABLE.equals(range.reason()) && profile.maskTableChunks()) {
                maskRange(masked, range.start(), range.end());
            }
        }
        return new String(masked);
    }

    private static void maskRange(char[] masked, int start, int end) {
        int from = Math.max(0, Math.min(start, masked.length));
        int to = Math.max(from, Math.min(end, masked.length));
        for (int i = from; i < to; i++) {
            if (masked[i] != '\n' && masked[i] != '\r') {
                masked[i] = ' ';
            }
        }
    }

    private static void mask(char[] masked, String text, Pattern pattern) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            for (int i = matcher.start(); i < matcher.end(); i++) {
                if (masked[i] != '\n' && masked[i] != '\r') {
                    masked[i] = ' ';
                }
            }
        }
    }

    private static void collect(Pattern pattern, String type, String text, Map<String, Candidate> unique) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            add(unique, matcher.start(), matcher.end(), type);
        }
    }

    private static void collectQuoted(String text, Map<String, Candidate> unique) {
        Matcher matcher = QUOTED.matcher(text);
        while (matcher.find()) {
            add(unique, matcher.start(1), matcher.end(1), "Concept");
        }
    }

    private static List<int[]> collectEmphasis(String text, Map<String, Candidate> unique) {
        List<int[]> suppressed = new ArrayList<>();
        Matcher matcher = EMPHASIS.matcher(text);
        while (matcher.find()) {
            int group = matcher.group(1) != null ? 1 : 2;
            String raw = matcher.group(group);
            int leading = raw.indexOf(raw.trim());
            int start = matcher.start(group) + Math.max(0, leading);
            String content = raw.trim();
            int end = start + content.length();
            if (content.length() < 2) {
                continue;
            }
            suppressed.add(new int[]{start, end});
            Matcher acronym = PAREN_ACRONYM.matcher(content);
            boolean parentheticalAcronym = false;
            while (acronym.find()) {
                int acronymStart = start + acronym.start(1);
                int acronymEnd = start + acronym.end(1);
                add(unique, acronymStart, acronymEnd,
                        typeFor(acronym.group(1), text, acronymEnd));
                parentheticalAcronym = true;
            }
            if (!parentheticalAcronym && content.matches("[A-Za-z][A-Za-z0-9 _-]{1,60}")) {
                add(unique, start, end, typeFor(content, text, end));
            }
        }
        return suppressed;
    }

    private void collectProfilePhrases(String text, Map<String, Candidate> unique, List<int[]> suppressed) {
        if (profile.sentenceSubjectPhrases()) {
            collectSentenceSubjects(text, unique, suppressed);
        }
        if (profile.cueCoordinatedPhrases()) {
            collectCuePhrases(text, unique, suppressed);
        }
        if (profile.propagateEmphasisTerms()) {
            collectPropagatedEmphasis(text, unique, suppressed);
        }
    }

    private static void collectSentenceSubjects(String text, Map<String, Candidate> unique,
                                                 List<int[]> suppressed) {
        Matcher matcher = SENTENCE_SUBJECT.matcher(text);
        while (matcher.find()) {
            int start = matcher.start(2);
            int end = matcher.end(2);
            if (isPhraseCandidate(text.substring(start, end)) && !isSuppressed(start, end, suppressed)) {
                add(unique, start, end, "Concept");
            }
        }
    }

    private static void collectCuePhrases(String text, Map<String, Candidate> unique,
                                           List<int[]> suppressed) {
        Matcher matcher = CUE_OBJECT.matcher(text);
        while (matcher.find()) {
            String captured = matcher.group(1);
            int base = matcher.start(1);
            Matcher separator = Pattern.compile("(?i)\\band\\b").matcher(captured);
            int partStart = 0;
            while (separator.find()) {
                addCuePhrase(captured, partStart, separator.start(), base, text, unique, suppressed);
                partStart = separator.end();
            }
            addCuePhrase(captured, partStart, captured.length(), base, text, unique, suppressed);
        }
    }

    private static void addCuePhrase(String captured, int from, int to, int base, String text,
                                     Map<String, Candidate> unique, List<int[]> suppressed) {
        int start = from;
        int end = to;
        while (start < end && Character.isWhitespace(captured.charAt(start))) start++;
        while (end > start && Character.isWhitespace(captured.charAt(end - 1))) end--;
        if (end - start < 2) return;
        String phrase = captured.substring(start, end);
        int absoluteStart = base + start;
        int absoluteEnd = base + end;
        if (isPhraseCandidate(phrase) && !isSuppressed(absoluteStart, absoluteEnd, suppressed)) {
            add(unique, absoluteStart, absoluteEnd, "Concept");
        }
    }

    private static boolean isPhraseCandidate(String phrase) {
        String[] words = phrase.split("[ \\t]+");
        if (words.length < 2 || words.length > 3) return false;
        for (String word : words) {
            if (!word.matches("[A-Za-z][A-Za-z0-9-]*") || isStopword(word)) return false;
        }
        return true;
    }

    private static void collectPropagatedEmphasis(String text, Map<String, Candidate> unique,
                                                   List<int[]> suppressed) {
        Matcher emphasis = EMPHASIS.matcher(text);
        while (emphasis.find()) {
            String raw = emphasis.group(emphasis.group(1) != null ? 1 : 2).trim();
            if (raw.isEmpty() || !raw.contains(" ") || raw.contains("(") || raw.contains(")")
                    || !raw.matches("[A-Za-z][A-Za-z0-9 _-]{1,60}")) {
                continue;
            }
            Pattern occurrence = Pattern.compile("(?i)(?<![A-Za-z0-9])"
                    + Pattern.quote(raw) + "(?![A-Za-z0-9])");
            Matcher matcher = occurrence.matcher(text);
            while (matcher.find()) {
                int start = matcher.start();
                int end = matcher.end();
                if (!isSuppressed(start, end, suppressed)) {
                    add(unique, start, end, typeFor(text.substring(start, end), text, end));
                }
            }
        }
    }

    private static void collectCapitalized(String text, Map<String, Candidate> unique,
                                           List<int[]> suppressed) {
        Matcher matcher = CAPITALIZED.matcher(text);
        while (matcher.find()) {
            String phrase = matcher.group();
            int phraseStart = matcher.start();
            List<int[]> tokens = new ArrayList<>();
            List<String> tokenText = new ArrayList<>();
            Matcher tokenMatcher = TOKEN.matcher(phrase);
            while (tokenMatcher.find()) {
                tokens.add(new int[]{phraseStart + tokenMatcher.start(), phraseStart + tokenMatcher.end()});
                tokenText.add(tokenMatcher.group());
            }
            if (tokens.isEmpty()) {
                continue;
            }
            if (!isStopword(tokenText.getFirst()) && !isStopword(tokenText.getLast())
                    && !isSuppressed(tokens.getFirst()[0], tokens.getLast()[1], suppressed)) {
                add(unique, tokens.getFirst()[0], tokens.getLast()[1], "Concept");
            }
            for (int i = 0; i < tokens.size(); i++) {
                String token = tokenText.get(i);
                boolean stopword = isStopword(token);
                if (!stopword && !isSuppressed(tokens.get(i)[0], tokens.get(i)[1], suppressed)) {
                    if (token.indexOf('-') >= 0 && token.length() > 2) {
                        add(unique, tokens.get(i)[0], tokens.get(i)[1], "Concept");
                    } else if (tokens.size() == 1 && token.length() >= 3) {
                        add(unique, tokens.get(i)[0], tokens.get(i)[1], "Concept");
                    }
                }
            }
        }
    }

    private static boolean isSuppressed(int start, int end, List<int[]> suppressed) {
        for (int[] range : suppressed) {
            if (start >= range[0] && end <= range[1]) {
                return true;
            }
        }
        return false;
    }

    private static boolean isStopword(String token) {
        return STOPWORDS.contains(token)
                || STOPWORDS.contains(token.length() > 1
                ? Character.toUpperCase(token.charAt(0)) + token.substring(1) : token);
    }

    private static String typeFor(String surface, String text, int end) {
        String tail = text.substring(Math.min(end, text.length()),
                Math.min(text.length(), end + 100));
        if (ALGORITHM_DEFINITION.matcher(tail).find()) {
            return "Algorithm";
        }
        return "Concept";
    }

    private static void add(Map<String, Candidate> unique, int start, int end, String type) {
        if (end - start < 2) {
            return;
        }
        unique.putIfAbsent(start + ":" + end, new Candidate(start, end, type));
    }

    private static List<RelationCandidate> relations(
            TextSegment segment, String text, int base, List<PreEntity> entities) {
        List<RelationCandidate> out = new ArrayList<>();
        int cursor = 0;
        for (String sentence : SENTENCE.split(text)) {
            int sentenceStart = text.indexOf(sentence, cursor);
            if (sentenceStart < 0) {
                sentenceStart = cursor;
            }
            int sentenceEnd = sentenceStart + sentence.length();
            cursor = sentenceEnd;
            Matcher cue = CUE.matcher(sentence);
            int emitted = 0;
            while (cue.find() && emitted < 20) {
                int cueStart = sentenceStart + cue.start();
                int cueEnd = sentenceStart + cue.end();
                PreEntity subject = nearest(entities, cueStart, true);
                PreEntity object = nearest(entities, cueEnd, false);
                if (subject == null || object == null || subject.mentionId().equals(object.mentionId())) {
                    continue;
                }
                out.add(new RelationCandidate(
                        subject.mentionId(),
                        predicate(cue.group(1)),
                        object.mentionId(),
                        segment.chunkId(),
                        base + sentenceStart,
                        base + sentenceEnd));
                emitted++;
            }
        }
        return out;
    }

    private static PreEntity nearest(List<PreEntity> entities, int offset, boolean before) {
        PreEntity best = null;
        for (PreEntity entity : entities) {
            if (before && entity.charEnd() <= offset) {
                if (best == null || entity.charEnd() > best.charEnd()) {
                    best = entity;
                }
            } else if (!before && entity.charStart() >= offset) {
                if (best == null || entity.charStart() < best.charStart()) {
                    best = entity;
                }
            }
        }
        return best;
    }

    private static String predicate(String cue) {
        String normalized = cue.toLowerCase(Locale.ROOT).trim().replaceAll("\\s+", "_");
        return switch (normalized) {
            case "is", "are" -> "is_a";
            default -> normalized;
        };
    }

    private static String sentenceContaining(String text, int offset) {
        int previous = text.lastIndexOf(". ", offset);
        int start = previous < 0 ? 0 : previous + 2;
        int end = text.indexOf(". ", offset);
        if (end < 0) {
            end = text.length();
        }
        return text.substring(start, Math.min(end + 1, text.length())).trim();
    }
}
