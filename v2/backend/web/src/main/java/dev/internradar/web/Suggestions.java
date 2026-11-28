package dev.internradar.web;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Pure autocomplete for profile roles and locations: a curated list merged with phrases derived from the current
 * catalogue. No Spring or database access, so normalization and ranking are unit tested directly.
 */
final class Suggestions {
    static final int LIMIT = 12;
    static final int MAX_QUERY = 80;
    static final int MIN_ROLE_COUNT = 2;

    static final List<String> ROLES = List.of(
            "Software Engineer Intern", "Backend Developer Intern", "Frontend Developer Intern",
            "Full Stack Developer Intern", "Machine Learning Engineer Intern", "AI Engineer Intern",
            "Data Scientist Intern", "Data Analyst Intern", "Data Engineer Intern", "DevOps Engineer Intern",
            "Cloud Engineer Intern", "Android Developer Intern", "iOS Developer Intern", "Cybersecurity Intern",
            "Computer Vision Intern", "Research Intern", "Product Management Intern", "UI/UX Designer Intern",
            "Quantitative Research Intern", "Embedded Systems Intern", "Software Development Engineer Intern",
            "Site Reliability Engineer Intern", "QA Automation Intern", "Mobile App Developer Intern",
            "NLP Engineer Intern", "Business Analyst Intern", "Product Analyst Intern", "Blockchain Developer Intern",
            "Game Developer Intern", "Hardware Engineer Intern", "Technical Writer Intern",
            "Software Engineer", "Backend Engineer", "Frontend Engineer", "Full Stack Engineer",
            "Machine Learning Engineer", "Data Scientist", "Data Analyst", "Data Engineer", "DevOps Engineer");

    // Remote is a separate profile flag, so it is never suggested as a location.
    static final List<String> LOCATIONS = List.of(
            "Bengaluru", "Hyderabad", "Pune", "Mumbai", "Delhi NCR", "Gurugram", "Noida", "Chennai", "Kolkata",
            "Ahmedabad", "Jaipur", "Kochi", "India", "Singapore", "Dubai", "London", "Berlin", "Amsterdam", "Toronto",
            "New York", "San Francisco");

    // Canonical display names for alias targets that are not curated, so e.g. Trivandrum shows once.
    private static final Map<String, String> PLACE_NAMES = placeNames();

    private static final Pattern BRACKETED = Pattern.compile("\\([^)]*\\)|\\[[^]]*]|\\{[^}]*}");
    private static final Pattern ROLE_CUT = Pattern.compile("\\s+[-–—/]\\s+|[|,:;]|\\s+@\\s+|\\s+at\\s+",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SENIORITY = Pattern.compile(
            "\\b(senior|sr|junior|jr|staff|principal|lead|entry[\\s-]level|new grads?|mid[\\s-]level|"
                    + "i{1,3}|iv|l[1-9]|level\\s*[1-9]|20\\d\\d|summer|winter|fall|spring|autumn)\\b\\.?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern WORK_MODE = Pattern.compile(
            "\\b(remote|hybrid|on[\\s-]?site|in[\\s-]office|wfh|work from home)\\b", Pattern.CASE_INSENSITIVE);
    private static final Set<String> GENERIC_ONLY = Set.of(
            "intern", "interns", "internship", "internships", "engineer", "developer", "trainee", "apprentice",
            "associate", "graduate", "and", "of", "the", "a", "an", "for", "&");
    private static final Pattern LOCATION_SPLIT = Pattern.compile("[,;/|•·]|\\s+[-–—]\\s+|\\s+or\\s+|\\s+and\\s+",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NOT_A_PLACE = Pattern.compile(
            "\\b(remote|hybrid|on[\\s-]?site|in[\\s-]office|wfh|work from home|anywhere|multiple|various|"
                    + "locations?|flexible|worldwide|global|distributed|tbd|n/?a)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern LETTER = Pattern.compile("\\p{L}");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private Suggestions() {}

    record Suggestion(String value, String origin, Integer count) {}

    /** A catalogue value with the number of active listings it appears in. */
    record Counted(String value, int count) {}

    enum Field {
        ROLES, LOCATIONS;

        static Field parse(String value) {
            if ("roles".equals(value)) return ROLES;
            if ("locations".equals(value)) return LOCATIONS;
            return null;
        }
    }

    static List<Suggestion> suggest(Field field, String query, List<Counted> catalogue) {
        return field == Field.ROLES
                ? rank(ROLES, rolePhrases(catalogue), query, Suggestions::roleKey)
                : rank(LOCATIONS, locationNames(catalogue), query, Suggestions::locationKey);
    }

    /** Role phrases from listing titles: seniority, level and location suffixes removed; kept when seen twice. */
    static List<Counted> rolePhrases(List<Counted> titles) {
        var tally = new Tally();
        for (var title : titles) {
            var phrase = rolePhrase(title.value());
            if (phrase != null) tally.add(roleKey(phrase), phrase, title.count());
        }
        return tally.counted(MIN_ROLE_COUNT, Map.of());
    }

    static String rolePhrase(String title) {
        if (title == null) return null;
        var value = BRACKETED.matcher(title).replaceAll(" ");
        value = ROLE_CUT.split(value, 2)[0];
        value = SENIORITY.matcher(value).replaceAll(" ");
        value = WORK_MODE.matcher(value).replaceAll(" ");
        var words = new ArrayList<>(List.of(SPACES.split(value.strip())));
        // Drop place names left at either end, e.g. "Backend Engineer Bengaluru".
        while (!words.isEmpty() && isPlaceWord(words.getLast())) words.removeLast();
        while (!words.isEmpty() && isPlaceWord(words.getFirst())) words.removeFirst();
        value = String.join(" ", words).replaceAll("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}+#)]+$", "").strip();
        if (value.length() < 3 || value.length() > 60 || !LETTER.matcher(value).find()) return null;
        var meaningful = false;
        for (var word : SPACES.split(value.toLowerCase(Locale.ROOT))) {
            if (!GENERIC_ONLY.contains(word)) meaningful = true;
        }
        return meaningful ? value : null;
    }

    private static boolean isPlaceWord(String word) {
        var key = Recommender.placeKey(word);
        return !key.isEmpty() && Recommender.placesWithin("India").contains(key);
    }

    /** Places from listing locations, split on separators and canonicalized via aliases (Bangalore → Bengaluru). */
    static List<Counted> locationNames(List<Counted> locations) {
        var tally = new Tally();
        for (var location : locations) {
            if (location.value() == null) continue;
            var withoutBrackets = BRACKETED.matcher(location.value()).replaceAll(" ");
            var seenInListing = new HashSet<String>();
            for (var part : LOCATION_SPLIT.split(withoutBrackets)) {
                var name = SPACES.matcher(part).replaceAll(" ").strip();
                if (name.length() < 3 || name.length() > 40 || !LETTER.matcher(name).find()
                        || NOT_A_PLACE.matcher(name).find()) {
                    continue;
                }
                var key = locationKey(name);
                if (key.isEmpty() || !seenInListing.add(key)) continue;
                tally.add(key, name, location.count());
            }
        }
        return tally.counted(1, PLACE_NAMES);
    }

    /**
     * Case-insensitive prefix or word-prefix matches (also on the canonical key, so "bangalore" finds Bengaluru),
     * curated first, then by catalogue count, then whole-value prefix matches before word matches.
     */
    static List<Suggestion> rank(List<String> curated, List<Counted> catalogue, String query,
                                 Function<String, String> key) {
        var q = query == null ? "" : SPACES.matcher(query).replaceAll(" ").strip().toLowerCase(Locale.ROOT);
        var qKey = q.isEmpty() ? "" : key.apply(q);
        var counts = new HashMap<String, Counted>();
        for (var entry : catalogue) counts.putIfAbsent(key.apply(entry.value()), entry);

        var candidates = new LinkedHashMap<String, Suggestion>();
        for (var value : curated) {
            var found = counts.get(key.apply(value));
            candidates.putIfAbsent(key.apply(value), new Suggestion(value, "curated", found == null ? null : found.count()));
        }
        for (var entry : catalogue) {
            candidates.putIfAbsent(key.apply(entry.value()), new Suggestion(entry.value(), "catalogue", entry.count()));
        }
        var order = new HashMap<String, Integer>();
        for (var k : candidates.keySet()) order.put(k, order.size());
        return candidates.entrySet().stream()
                .filter(e -> q.isEmpty() || matches(e.getValue().value().toLowerCase(Locale.ROOT), q)
                        || (!qKey.isEmpty() && matches(e.getKey(), qKey)))
                .sorted(Comparator.<Map.Entry<String, Suggestion>, Boolean>comparing(
                                e -> !"curated".equals(e.getValue().origin()))
                        .thenComparing(e -> e.getValue().count(), Comparator.nullsLast(Comparator.<Integer>reverseOrder()))
                        .thenComparing(e -> !q.isEmpty() && !e.getValue().value().toLowerCase(Locale.ROOT).startsWith(q))
                        .thenComparingInt(e -> order.get(e.getKey())))
                .limit(LIMIT).map(Map.Entry::getValue).toList();
    }

    /** True when the query starts the value or starts any word in it. */
    static boolean matches(String value, String query) {
        if (value.startsWith(query)) return true;
        for (int i = 1; i < value.length(); i++) {
            if (!Character.isLetterOrDigit(value.charAt(i - 1)) && Character.isLetterOrDigit(value.charAt(i))
                    && value.startsWith(query, i)) {
                return true;
            }
        }
        return false;
    }

    /** Alias-normalized place key, with every spelling of the NCR region folded into "delhi ncr". */
    static String locationKey(String value) {
        var key = Recommender.placeKey(value);
        return Recommender.placesWithin(value).contains("ncr") ? "delhi ncr" : key;
    }

    static String roleKey(String value) {
        return SPACES.matcher(value.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}+#/]+", " ")).replaceAll(" ").strip();
    }

    private static Map<String, String> placeNames() {
        var names = new HashMap<String, String>();
        for (var place : Recommender.placesWithin("India")) {
            names.put(place, titleCase(place));
        }
        names.put("new delhi", "New Delhi");
        names.put("delhi ncr", "Delhi NCR");
        for (var curated : LOCATIONS) names.put(locationKey(curated), curated);
        return Map.copyOf(names);
    }

    private static String titleCase(String value) {
        var out = new StringBuilder();
        for (var word : value.split(" ")) {
            if (!out.isEmpty()) out.append(' ');
            out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return out.toString();
    }

    /** Counts by key and remembers the most frequent spelling of each. */
    private static final class Tally {
        private final Map<String, Integer> totals = new LinkedHashMap<>();
        private final Map<String, Map<String, Integer>> spellings = new HashMap<>();

        void add(String key, String spelling, int count) {
            totals.merge(key, count, Integer::sum);
            spellings.computeIfAbsent(key, ignored -> new LinkedHashMap<>()).merge(spelling, count, Integer::sum);
        }

        List<Counted> counted(int minimum, Map<String, String> canonical) {
            var result = new ArrayList<Counted>();
            totals.forEach((key, total) -> {
                if (total < minimum) return;
                var name = canonical.get(key);
                if (name == null) {
                    name = spellings.get(key).entrySet().stream().max(Map.Entry.<String, Integer>comparingByValue()
                            .thenComparing(e -> !e.getKey().equals(e.getKey().toLowerCase(Locale.ROOT))))
                            .orElseThrow().getKey();
                }
                result.add(new Counted(name, total));
            });
            result.sort(Comparator.comparingInt(Counted::count).reversed().thenComparing(Counted::value));
            return List.copyOf(result);
        }
    }
}
