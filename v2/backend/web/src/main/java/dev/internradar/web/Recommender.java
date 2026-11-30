package dev.internradar.web;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Pure, deterministic ranking of catalogue listings for one student. No Spring or database access, so the
 * scoring rules can be unit tested directly. Eligibility is never inferred: the catalogue has no structured
 * eligibility data yet.
 */
final class Recommender {
    static final int LIMIT = 50;

    private static final int ROLE_TITLE_BASE = 30;
    private static final int ROLE_TITLE_RANGE = 20;
    private static final int ROLE_DESCRIPTION_BASE = 5;
    private static final int ROLE_DESCRIPTION_RANGE = 10;
    private static final int INTERNSHIP_POINTS = 15;
    private static final int LOCATION_POINTS = 15;
    private static final int REMOTE_POINTS = 10;
    private static final int FRESHNESS_POINTS = 10;
    private static final double FRESHNESS_HALF_LIFE_DAYS = 14;
    private static final int DESCRIPTION_SCAN_CHARS = 20_000;

    private static final Pattern INTERNSHIP = Pattern.compile(
            "\\b(interns?|internships?|trainees?|apprentices?|apprenticeships?)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern REMOTE = Pattern.compile("\\b(remote|wfh|work from home)\\b", Pattern.CASE_INSENSITIVE);
    // A remote role helps a student in India only when it is open there or names no region at all.
    private static final Pattern OPEN_REGIONS = Pattern.compile(
            "\\b(india|apac|asia|global|worldwide|anywhere)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern REMOTE_WORDS = Pattern.compile(
            "\\b(remote|wfh|work from home|friendly|first|only|fully|100%)\\b|[^\\p{L}\\p{N}]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG = Pattern.compile("<[^>]*>");
    private static final Pattern ENTITY = Pattern.compile("&#?[a-z0-9]+;", Pattern.CASE_INSENSITIVE);
    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}+#]+");
    private static final Set<String> SENIORITY_WORDS = Set.of(
            "senior", "staff", "principal", "lead", "manager", "director", "head", "vp", "chief");
    private static final Set<String> NONTECHNICAL_WORDS = Set.of(
            "marketing", "sale", "recruiting", "recruiter", "hr", "humanresources", "talentacquisition",
            "finance", "accounting", "accountant", "accountmanager", "accountexecutive", "customersuccess",
            "customerservice", "businessdevelopment", "partnership", "legal", "administrative");
    private static final Set<String> EMPLOYMENT_WORDS = Set.of(
            "intern", "internship", "trainee", "apprentice", "apprenticeship", "coop", "fulltime", "parttime",
            "contract", "contractor", "temporary", "permanent", "freelance", "volunteer", "remote", "hybrid", "onsite",
            "summer", "winter", "spring", "fall", "autumn", "graduate", "grad", "new", "entry", "level", "program");
    private static final String[][] COMPOUNDS = {
            {"\\bfront[\\s-]+end\\b", "frontend"},
            {"\\bback[\\s-]+end\\b", "backend"},
            {"\\bfull[\\s-]+stack\\b", "fullstack"},
            {"\\bdev[\\s-]+ops\\b", "devops"},
            {"\\bmachine learning\\b", "ml"},
            {"\\bsr\\b", "senior"},
            {"\\bfull[\\s-]+time\\b", "fulltime"},
            {"\\bpart[\\s-]+time\\b", "parttime"},
            {"\\bco[\\s-]+op\\b", "coop"},
            {"\\bon[\\s-]+site\\b", "onsite"},
            {"\\bhuman[\\s-]+resources\\b", "humanresources"},
            {"\\btalent[\\s-]+acquisition\\b", "talentacquisition"},
            {"\\bbusiness[\\s-]+development\\b", "businessdevelopment"},
            {"\\baccount[\\s-]+managers?\\b", "accountmanager"},
            {"\\baccount[\\s-]+executives?\\b", "accountexecutive"},
            {"\\bcustomer[\\s-]+success\\b", "customersuccess"},
            {"\\bcustomer[\\s-]+service\\b", "customerservice"},
    };
    private static final String[][] PLACE_ALIASES = {
            {"bangalore", "bengaluru"},
            {"gurgaon", "gurugram"},
            {"bombay", "mumbai"},
            {"madras", "chennai"},
            {"calcutta", "kolkata"},
            {"poona", "pune"},
            {"cochin", "kochi"},
            {"trivandrum", "thiruvananthapuram"},
    };
    private static final List<String> NCR = List.of(
            "ncr", "delhi", "new delhi", "gurugram", "noida", "ghaziabad", "faridabad");
    private static final List<String> INDIA = List.of(
            "india", "bengaluru", "mumbai", "delhi", "gurugram", "noida", "hyderabad", "pune", "chennai", "kolkata",
            "ahmedabad", "jaipur", "kochi", "chandigarh", "indore", "coimbatore", "thiruvananthapuram");
    // A preferred region matches any of its places; keys and places are already alias-normalized.
    private static final Map<String, List<String>> REGIONS = Map.of(
            "delhi ncr", NCR, "ncr", NCR, "ncr delhi", NCR, "national capital region", NCR, "india", INDIA);
    private static final Set<String> GENERIC_ROLE_WORDS = Arrays.stream(new String[] {
            "engineer", "engineering", "developer", "development", "dev", "programmer", "junior", "jr", "associate",
            "role", "position", "job", "and", "or", "of", "the", "a", "an", "for", "in", "at", "to", "with"})
            .map(Recommender::stem).collect(Collectors.toUnmodifiableSet());

    private Recommender() {}

    record Listing(UUID id, String title, String company, String location, String url, String description,
                   Instant postedAt, Instant firstSeenAt, boolean active, Instant closesAt, boolean internshipHint, boolean remoteHint, java.time.LocalDate closesOn) {
        Listing(UUID id, String title, String company, String location, String url, String description,
                Instant postedAt, Instant firstSeenAt, boolean active, Instant closesAt) {
            this(id, title, company, location, url, description, postedAt, firstSeenAt, active, closesAt, false, false, null);
        }
        Listing(UUID id, String title, String company, String location, String url, String description,
                Instant postedAt, Instant firstSeenAt, boolean active) {
            this(id, title, company, location, url, description, postedAt, firstSeenAt, active, null);
        }
    }

    record Preferences(List<String> roles, List<String> locations, boolean remote, boolean internshipsOnly) {
        Preferences(List<String> roles, List<String> locations, boolean remote) {
            this(roles, locations, remote, roles.stream().anyMatch(Recommender::isGenericInternshipRole));
        }
    }

    record Ranked(Listing listing, int score, List<String> reasons, boolean internship) {}

    private record Assessment(Ranked ranked, int roleIndex, double roleScore) {}

    /**
     * Personalized feed: listings matching no target role or outside the preferred places are excluded;
     * roles are interleaved for diversity.
     */
    static List<Ranked> personalized(List<Listing> listings, Preferences preferences, Instant now) {
        var groups = new LinkedHashMap<Integer, Deque<Assessment>>();
        assessedMatches(listings, preferences, now)
                .forEach(a -> groups.computeIfAbsent(a.roleIndex(), ignored -> new ArrayDeque<>()).add(a));
        // Groups are created in order of their best item, so the strongest role leads each round.
        var result = new ArrayList<Ranked>();
        var queues = new ArrayList<>(groups.values());
        while (result.size() < LIMIT && !queues.isEmpty()) {
            for (var iterator = queues.iterator(); iterator.hasNext() && result.size() < LIMIT; ) {
                var queue = iterator.next();
                result.add(queue.poll().ranked());
                if (queue.isEmpty()) iterator.remove();
            }
        }
        return List.copyOf(result);
    }

    /** Every listing that passes the personalized filters (role match and preferred places), best first, uncapped. */
    static List<Ranked> matches(List<Listing> listings, Preferences preferences, Instant now) {
        return assessedMatches(listings, preferences, now).map(Assessment::ranked).toList();
    }

    private static java.util.stream.Stream<Assessment> assessedMatches(
            List<Listing> listings, Preferences preferences, Instant now) {
        var roles = targetRoles(preferences.roles());
        if (roles.isEmpty()) return java.util.stream.Stream.empty();
        return listings.stream()
                .filter(listing -> !preferences.internshipsOnly() || isInternship(listing))
                .map(listing -> assess(listing, preferences, roles, now))
                .filter(assessment -> assessment.roleScore() > 0)
                .filter(assessment -> withinPreferredPlaces(assessment.ranked().listing(), preferences))
                .sorted(Comparator.comparingInt((Assessment a) -> a.ranked().score()).reversed()
                        .thenComparing(a -> a.ranked().listing(), newestFirst()));
    }

    /** Unpersonalized feed: the most recent listings, internships first. */
    static List<Ranked> recent(List<Listing> listings, Instant now) {
        return listings.stream().map(listing -> unpersonalized(listing, now))
                .sorted(Comparator.comparing(Ranked::internship).reversed()
                        .thenComparing(Ranked::listing, newestFirst()))
                .limit(LIMIT).toList();
    }

    /** Scores one listing without excluding it, e.g. for a student's saved listings. */
    static Ranked score(Listing listing, Preferences preferences, Instant now) {
        if (preferences == null || preferences.roles().isEmpty()) return unpersonalized(listing, now);
        return assess(listing, preferences, targetRoles(preferences.roles()), now).ranked();
    }

    static boolean isInternship(String title) {
        return title != null && INTERNSHIP.matcher(title).find();
    }

    static boolean isInternship(Listing listing) {
        return listing.internshipHint() || isInternship(listing.title());
    }

    private static Ranked unpersonalized(Listing listing, Instant now) {
        boolean internship = isInternship(listing);
        var reasons = new ArrayList<String>();
        if (internship) reasons.add("Internship");
        if (ageDays(listing, now) <= 30) reasons.add("Recently posted");
        int score = (internship ? INTERNSHIP_POINTS : 0) + freshness(listing, now);
        return new Ranked(listing, score, List.copyOf(reasons), internship);
    }

    static boolean isGenericInternshipRole(String role) {
        return isInternship(role) && tokens(role).stream().allMatch(word ->
                EMPLOYMENT_WORDS.contains(word) || Set.of("a", "an", "for", "the").contains(word)
                        || word.matches("20\\d{2}"));
    }

    private record TargetRole(String label, Set<String> words, Set<String> seniority) {}

    private static List<TargetRole> targetRoles(List<String> roles) {
        var targets = new ArrayList<TargetRole>();
        for (String role : roles) {
            if (role == null || role.isBlank()) continue;
            var words = tokens(role);
            var meaningful = new HashSet<>(words);
            meaningful.removeAll(GENERIC_ROLE_WORDS);
            meaningful.removeAll(EMPLOYMENT_WORDS);
            meaningful.removeAll(SENIORITY_WORDS);
            meaningful.removeIf(word -> word.matches("\\d+"));
            if (!meaningful.isEmpty()) targets.add(new TargetRole(role.strip(), meaningful,
                    words.stream().filter(SENIORITY_WORDS::contains).collect(Collectors.toUnmodifiableSet())));
        }
        return targets;
    }

    private static Assessment assess(Listing listing, Preferences preferences, List<TargetRole> roles, Instant now) {
        var titleWords = tokens(listing.title());
        boolean seniorTitle = titleWords.stream().anyMatch(SENIORITY_WORDS::contains);
        boolean nontechnicalTitle = titleWords.stream().anyMatch(NONTECHNICAL_WORDS::contains);
        Set<String> descriptionWords = null;
        int bestIndex = -1;
        double best = 0;
        boolean bestInTitle = false;
        for (int i = 0; i < roles.size(); i++) {
            var role = roles.get(i);
            var words = role.words();
            double titleShare = share(words, titleWords);
            // Extra evidence is needed for a senior or nontechnical title; its description cannot override it.
            if ((!role.seniority().isEmpty() && !titleWords.containsAll(role.seniority()))
                    || (seniorTitle && (titleShare < 1 || role.seniority().isEmpty()))
                    || (nontechnicalTitle && (titleShare < 1 || words.stream().noneMatch(NONTECHNICAL_WORDS::contains)))) {
                continue;
            }
            double score;
            boolean inTitle = titleShare > 0;
            if (inTitle) {
                score = ROLE_TITLE_BASE + ROLE_TITLE_RANGE * titleShare;
            } else {
                if (descriptionWords == null) descriptionWords = tokens(plainText(listing.description()));
                double descriptionShare = share(words, descriptionWords);
                score = descriptionShare > 0 ? ROLE_DESCRIPTION_BASE + ROLE_DESCRIPTION_RANGE * descriptionShare : 0;
            }
            if (score > best) {
                best = score;
                bestIndex = i;
                bestInTitle = inTitle;
            }
        }

        var reasons = new ArrayList<String>();
        double total = best;
        if (bestIndex >= 0) {
            reasons.add((bestInTitle ? "Matches " : "Mentions ") + roles.get(bestIndex).label());
        }
        boolean internship = isInternship(listing);
        if (internship) {
            total += INTERNSHIP_POINTS;
            reasons.add("Internship");
        }
        var place = matchingLocation(listing.location(), preferences.locations());
        if (place != null) {
            total += LOCATION_POINTS;
            reasons.add(place);
        }
        if (preferences.remote() && remoteFromIndia(listing)) {
            total += REMOTE_POINTS;
            reasons.add("Remote-friendly");
        }
        total += freshness(listing, now);
        var age = ageLabel(listing, now);
        if (age != null) reasons.add(age);

        int score = (int) Math.max(0, Math.min(100, Math.round(total)));
        return new Assessment(new Ranked(listing, score, List.copyOf(reasons), internship), bestIndex, best);
    }

    private static double share(Set<String> wanted, Set<String> present) {
        int matched = 0;
        for (String word : wanted) if (present.contains(word)) matched++;
        return (double) matched / wanted.size();
    }

    /**
     * Preferred locations are a hard filter: a listing must be in one of them, or be remote when the
     * student accepts remote work. With no locations, every place qualifies.
     */
    static boolean withinPreferredPlaces(Listing listing, Preferences preferences) {
        var wanted = preferences.locations();
        if (wanted == null || wanted.stream().allMatch(value -> value == null || value.isBlank())) return true;
        if (matchingLocation(listing.location(), wanted) != null) return true;
        return preferences.remote() && remoteFromIndia(listing);
    }

    private static String matchingLocation(String listingLocation, List<String> wanted) {
        if (listingLocation == null || wanted == null) return null;
        var haystack = " " + placeKey(listingLocation) + " ";
        for (String location : wanted) {
            if (location == null || location.isBlank()) continue;
            for (String needle : placesWithin(location)) {
                // Whole-word containment, so "India" never matches "Indiana".
                if (!needle.isEmpty() && haystack.contains(" " + needle + " ")) return location.strip();
            }
        }
        return null;
    }

    /** The normalized places a preferred location covers: a region expands to its cities, anything else to itself. */
    static List<String> placesWithin(String location) {
        var key = placeKey(location);
        return REGIONS.getOrDefault(key, List.of(key));
    }

    /** Lower-case, punctuation-free, alias-normalized form of a place, e.g. "Bangalore," and "bengaluru" agree. */
    static String placeKey(String value) {
        if (value == null) return "";
        var normalized = " " + NON_WORD.matcher(value.toLowerCase(Locale.ROOT)).replaceAll(" ").strip() + " ";
        for (String[] alias : PLACE_ALIASES) {
            normalized = normalized.replace(" " + alias[0] + " ", " " + alias[1] + " ");
        }
        return normalized.strip();
    }

    private static boolean mentionsRemote(String value) {
        return value != null && REMOTE.matcher(value).find();
    }

    static boolean remoteFromIndia(Listing listing) {
        return "india_compatible".equals(remoteRegion(listing));
    }

    static String remoteRegion(Listing listing) {
        var where = listing.location();
        if (!listing.remoteHint() && !mentionsRemote(where)
                && !((where == null || where.isBlank()) && mentionsRemote(listing.title()))) return "not_remote";
        if (where == null || where.isBlank() || REMOTE_WORDS.matcher(where).replaceAll("").isBlank()) {
            return "region_not_stated";
        }
        if (OPEN_REGIONS.matcher(where).find() || matchingLocation(where, List.of("India")) != null) {
            return "india_compatible";
        }
        // A geographic label outside our India compatibility rules is not positive evidence.
        return "restricted_elsewhere";
    }

    private static int freshness(Listing listing, Instant now) {
        double days = ageDays(listing, now);
        return (int) Math.round(FRESHNESS_POINTS * Math.pow(0.5, days / FRESHNESS_HALF_LIFE_DAYS));
    }

    private static double ageDays(Listing listing, Instant now) {
        var reference = reference(listing);
        if (reference == null || now == null) return Double.MAX_VALUE;
        long seconds = Math.max(0, Duration.between(reference, now).getSeconds());
        return seconds / 86_400.0;
    }

    private static String ageLabel(Listing listing, Instant now) {
        double days = ageDays(listing, now);
        if (days > 30) return null;
        String verb = listing.postedAt() != null ? "Posted" : "Found";
        long whole = (long) Math.floor(days);
        if (whole == 0) return verb + " today";
        if (whole == 1) return verb + " yesterday";
        return verb + " " + whole + " days ago";
    }

    private static Instant reference(Listing listing) {
        return listing.postedAt() != null ? listing.postedAt() : listing.firstSeenAt();
    }

    private static Comparator<Listing> newestFirst() {
        return Comparator.comparing(Recommender::reference, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Listing::id, Comparator.nullsLast(Comparator.naturalOrder()));
    }

    private static String plainText(String html) {
        if (html == null) return "";
        var limited = html.length() > DESCRIPTION_SCAN_CHARS ? html.substring(0, DESCRIPTION_SCAN_CHARS) : html;
        return ENTITY.matcher(TAG.matcher(limited).replaceAll(" ")).replaceAll(" ");
    }

    static Set<String> tokens(String text) {
        if (text == null || text.isBlank()) return Set.of();
        var normalized = text.toLowerCase(Locale.ROOT);
        for (String[] compound : COMPOUNDS) normalized = normalized.replaceAll(compound[0], compound[1]);
        var words = new HashSet<String>();
        for (String word : NON_WORD.split(normalized)) {
            if (!word.isEmpty()) words.add(stem(word));
        }
        return words;
    }

    private static String stem(String word) {
        return word.length() > 3 && word.endsWith("s") && !word.endsWith("ss")
                ? word.substring(0, word.length() - 1) : word;
    }
}
