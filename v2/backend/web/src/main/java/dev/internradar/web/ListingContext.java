package dev.internradar.web;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** A student's editable lines, independent of any text captured by catalogue sources. */
record ListingContext(List<String> overview, List<String> responsibilities, List<String> requiredQualifications,
                      List<String> preferredQualifications, List<String> eligibility) {
    static final int MAX_PASTE = 20_000;
    static final int MAX_LINES = 25;
    static final int MAX_LINE = 500;
    static final ListingContext EMPTY = new ListingContext(List.of(), List.of(), List.of(), List.of(), List.of());
    private static final Pattern BULLET = Pattern.compile("^(?:[-*+•▪◦‣–—]|[0-9]{1,3}[.)])\\h+");
    private static final Pattern MARKDOWN_HEADING = Pattern.compile("^#{1,6}\\h+");
    private static final Pattern HORIZONTAL_SPACE = Pattern.compile("\\h+");

    static ListingContext confirmed(ListingContext input) {
        return new ListingContext(checked(input.overview), checked(input.responsibilities),
                checked(input.requiredQualifications), checked(input.preferredQualifications), checked(input.eligibility));
    }

    /** Extract only from explicitly labelled sections. Never turn unlabelled text into qualifications. */
    static ListingContext extract(String text) {
        if (text == null || text.length() > MAX_PASTE || !StandardCharsets.UTF_8.newEncoder().canEncode(text)
                || text.codePoints().anyMatch(cp -> Character.isISOControl(cp) && cp != '\n' && cp != '\r' && cp != '\t')) {
            throw invalid("Paste plain text of at most " + MAX_PASTE + " characters");
        }
        var sections = new EnumMap<Section, List<String>>(Section.class);
        for (var section : Section.values()) sections.put(section, new ArrayList<>());
        Section current = null;
        for (String raw : text.split("\\R")) {
            var line = trim(raw);
            if (line.isEmpty()) continue;
            var bullet = BULLET.matcher(line);
            boolean bulleted = bullet.find();
            if (!bulleted) {
                var markdown = MARKDOWN_HEADING.matcher(line);
                boolean headingMarker = markdown.find();
                var label = headingMarker ? trim(line.substring(markdown.end())) : line;
                boolean bold = label.length() > 4 && label.startsWith("**") && label.endsWith("**");
                if (bold) label = trim(label.substring(2, label.length() - 2));
                boolean colon = label.endsWith(":");
                if (colon) label = trim(label.substring(0, label.length() - 1));
                label = HORIZONTAL_SPACE.matcher(label).replaceAll(" ").toLowerCase(Locale.ROOT);
                var section = Section.heading(label);
                if (section != null || headingMarker || bold || colon || Section.outside(label)) {
                    current = section;
                    continue;
                }
            }
            if (current == null) continue;
            String value = bulleted ? trim(line.substring(bullet.end())) : line;
            List<String> lines = sections.get(current);
            if (!value.isEmpty() && value.length() <= MAX_LINE && lines.size() < MAX_LINES) lines.add(value);
        }
        return new ListingContext(List.copyOf(sections.get(Section.OVERVIEW)),
                List.copyOf(sections.get(Section.RESPONSIBILITIES)), List.copyOf(sections.get(Section.REQUIRED)),
                List.copyOf(sections.get(Section.PREFERRED)), List.copyOf(sections.get(Section.ELIGIBILITY)));
    }

    private static List<String> checked(List<String> input) {
        if (input == null || input.size() > MAX_LINES) {
            throw invalid("Each section must be an array of at most " + MAX_LINES + " lines");
        }
        var lines = new ArrayList<String>();
        for (String raw : input) {
            if (raw == null || raw.length() > MAX_LINE || trim(raw).isEmpty()
                    || !StandardCharsets.UTF_8.newEncoder().canEncode(raw)
                    || raw.codePoints().anyMatch(cp -> (Character.isISOControl(cp) && cp != '\t')
                            || cp == 0x2028 || cp == 0x2029)) {
                throw invalid("Each entry must be a nonblank single line of at most " + MAX_LINE + " characters");
            }
            lines.add(trim(raw));
        }
        return List.copyOf(lines);
    }

    private static String trim(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && isSpace(value.charAt(start))) start++;
        while (start < end && isSpace(value.charAt(end - 1))) end--;
        return value.substring(start, end);
    }

    private static boolean isSpace(char value) {
        return Character.isWhitespace(value) || Character.isSpaceChar(value);
    }

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private enum Section {
        OVERVIEW, RESPONSIBILITIES, REQUIRED, PREFERRED, ELIGIBILITY;

        static Section heading(String label) {
            return switch (label) {
                case "overview", "role overview", "job overview", "about the role", "about this role", "the role" -> OVERVIEW;
                case "responsibilities", "key responsibilities", "duties", "what you'll do", "what you’ll do", "what you will do" -> RESPONSIBILITIES;
                case "required qualifications", "minimum qualifications", "basic qualifications", "requirements",
                        "required skills", "must have", "must-have qualifications" -> REQUIRED;
                case "preferred qualifications", "desired qualifications", "preferred skills", "nice to have", "nice-to-have" -> PREFERRED;
                case "eligibility", "eligibility criteria", "who can apply" -> ELIGIBILITY;
                default -> null;
            };
        }

        static boolean outside(String label) {
            return switch (label) {
                case "qualifications", "skills", "experience", "what we're looking for", "what we’re looking for",
                        "benefits", "perks", "compensation", "salary", "location", "about us", "about the company",
                        "how to apply", "application process", "equal opportunity", "equal opportunity employer" -> true;
                default -> false;
            };
        }
    }
}
