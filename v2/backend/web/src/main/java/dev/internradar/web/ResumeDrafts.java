package dev.internradar.web;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Pure, deterministic rendering and skill evidence. No catalogue text or inferred student claims. */
final class ResumeDrafts {
    private static final int MAX_LINES = 25;
    private static final int MAX_LINE = 500;
    private static final int MAX_SKILL = 100;
    private static final Pattern WHITESPACE = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final List<String> SKILL_PREFIXES = List.of("skill: ", "knowledge of ", "familiarity with ");
    private static final Facts EMPTY = new Facts(List.of(), List.of(), List.of(), List.of());

    private ResumeDrafts() {}

    record Facts(List<String> education, List<String> skills, List<String> projects, List<String> experience) {}
    record Listing(UUID id, String title, String company, String url) {}
    record Evidence(String requirement, String status, List<String> matchedSkills) {}
    record Preview(Listing listing, String text, String digest, List<Evidence> evidence) {}

    static Facts emptyFacts() {
        return EMPTY;
    }

    static Facts confirmedFacts(Facts input) {
        if (input == null) throw invalid("Confirmed facts are required");
        return new Facts(lines(input.education(), MAX_LINE, "Education"), lines(input.skills(), MAX_SKILL, "Skills"),
                lines(input.projects(), MAX_LINE, "Projects"), lines(input.experience(), MAX_LINE, "Experience"));
    }

    static List<String> requirements(List<String> input) {
        return input == null ? List.of() : lines(input, MAX_LINE, "Requirements");
    }

    private static List<String> lines(List<String> input, int maxLength, String label) {
        if (input == null || input.size() > MAX_LINES) throw invalid(label + " must have at most " + MAX_LINES + " lines");
        var result = new ArrayList<String>();
        for (String raw : input) {
            if (raw == null || raw.length() > maxLength || !StandardCharsets.UTF_8.newEncoder().canEncode(raw)
                    || raw.codePoints().anyMatch(ResumeDrafts::invalidLineCharacter) || key(raw).isEmpty()) {
                throw invalid(label + " must contain nonblank single lines of at most " + maxLength + " characters");
            }
            result.add(raw.strip());
        }
        return List.copyOf(result);
    }

    private static boolean invalidLineCharacter(int cp) {
        return (Character.isISOControl(cp) && cp != '\t') || cp == 0x2028 || cp == 0x2029;
    }

    static Preview generate(UUID owner, Listing listing, Facts facts, List<String> requirements) {
        var skillPatterns = new LinkedHashMap<String, Pattern>();
        var seen = new HashSet<String>();
        for (String skill : facts.skills()) {
            String key = key(skill);
            if (seen.add(key)) skillPatterns.put(skill, phrase(key));
        }

        var supportedSkills = new HashSet<String>();
        var evidence = new ArrayList<Evidence>();
        for (String requirement : requirements) {
            String line = key(requirement);
            String direct = plainSkill(line);
            var exact = skillPatterns.keySet().stream()
                    .filter(skill -> key(skill).equals(direct) || (direct.endsWith(".") && key(skill).equals(direct.substring(0, direct.length() - 1))))
                    .toList();
            if (!exact.isEmpty()) {
                exact.stream().map(ResumeDrafts::key).forEach(supportedSkills::add);
                evidence.add(new Evidence(requirement, "supported", exact));
            } else {
                var mentioned = skillPatterns.entrySet().stream().filter(entry -> entry.getValue().matcher(line).find())
                        .map(java.util.Map.Entry::getKey).toList();
                evidence.add(new Evidence(requirement, mentioned.isEmpty() ? "not_found" : "needs_clarification", mentioned));
            }
        }
        var relevantPhrases = skillPatterns.entrySet().stream().filter(entry -> supportedSkills.contains(key(entry.getKey())))
                .map(java.util.Map.Entry::getValue).toList();

        var text = new StringBuilder();
        section(text, "Education", facts.education());
        section(text, "Skills", reorder(facts.skills(), line -> supportedSkills.contains(key(line))));
        section(text, "Projects", reorder(facts.projects(), line -> mentions(relevantPhrases, line)));
        section(text, "Experience", reorder(facts.experience(), line -> mentions(relevantPhrases, line)));
        String rendered = text.toString();
        return new Preview(listing, rendered, digest(owner, listing, facts, rendered, evidence), List.copyOf(evidence));
    }

    private static String plainSkill(String line) {
        String unbulleted = line.replaceFirst("^(?:[-*•] |[0-9]{1,2}[.)] )", "");
        for (String prefix : SKILL_PREFIXES) {
            if (unbulleted.startsWith(prefix)) return unbulleted.substring(prefix.length());
        }
        return unbulleted;
    }

    private static Pattern phrase(String skill) {
        // A dot inside a technology name is not a word boundary (Node vs Node.js); a sentence-ending dot is.
        String nameChar = "[\\p{L}\\p{M}\\p{N}_+#]";
        return Pattern.compile("(?<!" + nameChar + ")(?<!" + nameChar + "[.])"
                + Pattern.quote(skill) + "(?!" + nameChar + ")(?![.]" + nameChar + ")");
    }

    private static String key(String value) {
        return WHITESPACE.matcher(value).replaceAll(" ").strip().toLowerCase(Locale.ROOT);
    }

    private static boolean mentions(List<Pattern> phrases, String raw) {
        String line = key(raw);
        return phrases.stream().anyMatch(phrase -> phrase.matcher(line).find());
    }

    private static List<String> reorder(List<String> lines, java.util.function.Predicate<String> relevant) {
        // Stream sorting is stable: equally relevant facts retain the student's order.
        return lines.stream().sorted(Comparator.comparing(line -> !relevant.test(line))).toList();
    }

    private static void section(StringBuilder text, String heading, List<String> lines) {
        if (lines.isEmpty()) return;
        if (!text.isEmpty()) text.append('\n');
        text.append(heading).append('\n');
        for (String line : lines) text.append("- ").append(line).append('\n');
    }

    private static String digest(UUID owner, Listing listing, Facts facts, String text, List<Evidence> evidence) {
        // SHA-256 over UTF-8 fields framed by 32-bit byte lengths and list counts, in this fixed order.
        // Version the domain string if the canonical format changes; no dependence on JSON key ordering.
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        add(digest, "internradar-resume-v1");
        add(digest, owner.toString());
        add(digest, listing.id().toString());
        add(digest, listing.title());
        add(digest, listing.company());
        add(digest, listing.url());
        add(digest, facts.education());
        add(digest, facts.skills());
        add(digest, facts.projects());
        add(digest, facts.experience());
        add(digest, text);
        add(digest, evidence.size());
        for (Evidence row : evidence) {
            add(digest, row.requirement());
            add(digest, row.status());
            add(digest, row.matchedSkills());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void add(MessageDigest digest, String input) {
        byte[] bytes = Objects.requireNonNull(input).getBytes(StandardCharsets.UTF_8);
        add(digest, bytes.length);
        digest.update(bytes);
    }

    private static void add(MessageDigest digest, List<String> values) {
        add(digest, values.size());
        values.forEach(value -> add(digest, value));
    }

    private static void add(MessageDigest digest, int value) {
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(value).array());
    }

    static ResponseStatusException invalid(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}
