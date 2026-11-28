package dev.internradar.research;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Company and location normalisation ported from the legacy {@code normalize.py} and {@code boards.py}. */
final class Names {
    private static final Set<String> COMPANY_SUFFIXES = Set.of(
            "pvt", "private", "ltd", "limited", "inc", "incorporated", "llc", "llp", "corp",
            "corporation", "co", "company", "technologies", "technology", "solutions", "labs",
            "software", "services", "systems", "group", "gmbh", "plc", "india");
    // Suffixes that differ between how the press and a careers page name a company.
    private static final Set<String> NAME_NOISE = Set.of("ai", "jobs", "careers", "hq", "labs", "technologies", "tech", "io");
    private static final List<String> INDIA_PLACES = List.of(
            "india", "bengaluru", "bangalore", "bengaluru urban", "blr", "mumbai", "bombay", "delhi", "new delhi",
            "ncr", "gurugram", "gurgaon", "noida", "hyderabad", "pune", "chennai", "madras", "kolkata", "calcutta",
            "ahmedabad", "jaipur", "kochi", "chandigarh", "indore", "coimbatore", "thiruvananthapuram",
            "bhubaneswar", "mysuru");
    private static final List<String> REMOTE_WORDS = List.of("remote", "wfh", "work from home", "anywhere", "worldwide");
    // A remote role naming one of these is open to candidates in India.
    private static final List<String> INDIA_OPEN_REGIONS = List.of("india", "apac", "asia", "global", "worldwide", "anywhere");
    // Words that may accompany "remote" without naming a region.
    private static final List<String> REMOTE_FILLER = List.of(
            "remote", "wfh", "work from home", "fully", "first", "only", "friendly", "ok", "option", "optional", "role");
    private static final Pattern JOBS_AT = Pattern.compile("^\\s*jobs at\\s+", Pattern.CASE_INSENSITIVE);
    private static final Pattern NON_ASCII = Pattern.compile("[^\\x00-\\x7F]");
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");

    private Names() {}

    /** Lowercase, strip accents, turn every non-alphanumeric run into one space. */
    static String fold(String text) {
        String ascii = NON_ASCII.matcher(Normalizer.normalize(text, Normalizer.Form.NFKD)).replaceAll("");
        return NON_ALNUM.matcher(ascii.toLowerCase(Locale.ROOT).replace("&", " and ")).replaceAll(" ").strip();
    }

    static String normalizeCompany(String name) {
        var words = new ArrayList<>(words(fold(name)));
        if (!words.isEmpty() && words.getFirst().equals("the")) {
            words.removeFirst();
        }
        while (words.size() > 1 && COMPANY_SUFFIXES.contains(words.getLast())) {
            words.removeLast();
        }
        return String.join(" ", words);
    }

    /** Catalogue company slug for a company name, or empty when the name has no ASCII letters or digits. */
    static String companySlug(String name) {
        return normalizeCompany(name).replace(' ', '-');
    }

    /** "Jobs at Sarvam AI", "Sarvam Jobs" and "SarvamAI" all become "sarvam". */
    static String coreName(String name) {
        var words = words(normalizeCompany(JOBS_AT.matcher(name).replaceFirst("")));
        var kept = words.stream().filter(word -> !NAME_NOISE.contains(word)).toList();
        String joined = String.join("", kept.isEmpty() ? words : kept);
        return joined.endsWith("ai") ? joined.substring(0, joined.length() - 2) : joined;
    }

    static List<String> slugCandidates(String company) {
        var words = words(normalizeCompany(company));
        if (words.isEmpty()) {
            return List.of();
        }
        String joined = String.join("", words);
        String base = joined.endsWith("ai") && joined.length() > 2 ? joined.substring(0, joined.length() - 2) : joined;
        var candidates = new LinkedHashSet<String>();
        for (String candidate : List.of(joined, String.join("-", words), base, base + "ai", base + "-ai", base + "hq")) {
            if (candidate.length() >= 3 && SourceAdapter.BOARD_SLUG.matcher(candidate).matches()) {
                candidates.add(candidate);
            }
        }
        return List.copyOf(candidates);
    }

    static boolean mentionsRemote(String location) {
        return location != null && containsAny(padded(location), REMOTE_WORDS);
    }

    /**
     * True for a role located in India or an Indian city, or a remote role open to India: one that names
     * India, APAC, Asia, global, worldwide or anywhere, or names no region at all ("Remote"). A remote
     * role naming any other place ("US-Remote", "Remote - Europe") does not count.
     */
    static boolean openToIndia(Posting posting) {
        String location = posting.location() == null ? "" : posting.location();
        String padded = padded(location);
        if (containsAny(padded, INDIA_PLACES)) {
            return true;
        }
        if (!posting.remote() && !containsAny(padded, REMOTE_WORDS)) {
            return false;
        }
        if (containsAny(padded, INDIA_OPEN_REGIONS)) {
            return true;
        }
        String rest = padded;
        for (String filler : REMOTE_FILLER) {
            rest = rest.replace(" " + filler + " ", "  ");
        }
        return rest.isBlank();
    }

    private static String padded(String text) {
        return " " + fold(text) + " ";
    }

    private static boolean containsAny(String padded, List<String> phrases) {
        for (String phrase : phrases) {
            if (padded.contains(" " + phrase + " ")) {
                return true;
            }
        }
        return false;
    }

    private static List<String> words(String folded) {
        return folded.isEmpty() ? List.of() : Arrays.asList(folded.split(" "));
    }
}
