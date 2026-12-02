package dev.internradar.web;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Deterministic, local suggestions. Context is evidence for relevance, never text for a résumé claim. */
final class StudioEngine {
    static final int MAX_LINES = 120;
    static final int MAX_LINE = 2400;
    static final int MAX_TOTAL = 80_000;
    private static final int DEFAULT_PROJECTS = 3;
    private static final int MAX_SELECTED = 8;
    private static final Pattern SPACE = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final String TECH_CHAR = "[\\p{L}\\p{M}\\p{N}_+#]";

    private StudioEngine() {}

    record Evidence(String section, String line, String technology) {}
    record Project(String repository, String url, boolean fork, String contribution, List<String> technologies,
                   boolean selected, boolean eligible, List<Evidence> evidence) {}
    record Rewrite(String repository, String before, String after) {}
    record Suggestion(List<Project> projects, List<Rewrite> rewrites, List<String> lines,
                      List<ResumeDrafts.Evidence> evidence) {}
    private record Candidate(String key, String repository, String url, boolean fork, String contribution,
                             List<String> technologies, List<Evidence> evidence, int score) {
        boolean eligible() { return !clean(contribution).isEmpty(); }
    }
    private record Section(String name, List<String> lines, int weight) {}

    static Suggestion suggest(ResumeDrafts.Facts facts, ListingContext context, Portfolio portfolio,
                              List<String> selectedRepositories) {
        var sections = List.of(new Section("requiredQualifications", context.requiredQualifications(), 4),
                new Section("preferredQualifications", context.preferredQualifications(), 3),
                new Section("responsibilities", context.responsibilities(), 2), new Section("overview", context.overview(), 1));
        var candidates = new LinkedHashMap<String, Candidate>();
        for (var project : portfolio.projects()) {
            String key = key(project.repository());
            if (candidates.containsKey(key)) continue;
            int score = 0;
            var matches = new ArrayList<Evidence>();
            var seen = new HashSet<String>();
            for (String technology : project.technologies()) {
                if (!seen.add(key(technology))) continue;
                Pattern phrase = phrase(technology);
                int weight = 0;
                for (var section : sections) {
                    for (var line : section.lines()) {
                        if (phrase.matcher(key(line)).find()) {
                            matches.add(new Evidence(section.name(), line, technology));
                            weight = Math.max(weight, section.weight());
                            break; // At most one representative line per technology per section.
                        }
                    }
                }
                score += weight;
            }
            candidates.put(key, new Candidate(key, project.repository(), project.url(), Boolean.TRUE.equals(project.fork()),
                    project.contribution(), project.technologies(), List.copyOf(matches), score));
        }

        var ranked = candidates.values().stream().sorted(Comparator.comparing(Candidate::eligible).reversed()
                .thenComparing(Comparator.comparingInt(Candidate::score).reversed())
                .thenComparing(Candidate::key)).toList();
        Set<String> selected = selectedRepositories == null
                ? new HashSet<>(ranked.stream().filter(Candidate::eligible)
                        .filter(candidate -> candidate.score() > 0 || context.equals(ListingContext.EMPTY)).limit(DEFAULT_PROJECTS).map(Candidate::key).toList())
                : selected(selectedRepositories, candidates);
        var projects = new ArrayList<Project>();
        var rewrites = new ArrayList<Rewrite>();
        var capabilities = new LinkedHashMap<String, String>();
        facts.skills().forEach(value -> capabilities.putIfAbsent(key(value), value));
        for (var project : ranked) {
            boolean include = selected.contains(project.key());
            projects.add(new Project(project.repository(), project.url(), project.fork(), project.contribution(),
                    project.technologies(), include, project.eligible(), project.evidence()));
            if (!include) continue;
            // Foreground an intact matching clause; never splice in job-post wording.
            rewrites.add(new Rewrite(project.repository(), project.contribution(), "- " + project.repository()
                    + (project.fork() ? " (fork)" : "") + " — " + foreground(project)));
            project.technologies().forEach(value -> capabilities.putIfAbsent(key(value), value));
        }
        var lines = new ArrayList<String>();
        section(lines, "Education", facts.education().stream().map(StudioEngine::bullet).toList());
        section(lines, "Skills", facts.skills().stream().map(StudioEngine::bullet).toList());
        section(lines, "Projects", Stream.concat(rewrites.stream().map(Rewrite::after),
                facts.projects().stream().map(StudioEngine::bullet)).toList());
        section(lines, "Experience", facts.experience().stream().map(StudioEngine::bullet).toList());
        var requirements = Stream.concat(context.requiredQualifications().stream(), context.preferredQualifications().stream())
                .distinct().toList();
        // Reuse the conservative V8 classifier. A qualification with extra conditions is not confirmed by a keyword.
        var evidenceFacts = new ResumeDrafts.Facts(List.of(), List.copyOf(capabilities.values()), List.of(), List.of());
        var evidence = ResumeDrafts.generate(new java.util.UUID(0, 0),
                new ResumeDrafts.Listing(new java.util.UUID(0, 0), "", "", ""), evidenceFacts, requirements).evidence();
        return new Suggestion(List.copyOf(projects), List.copyOf(rewrites), List.copyOf(lines), evidence);
    }

    private static Set<String> selected(List<String> repositories, LinkedHashMap<String, Candidate> candidates) {
        if (repositories.size() > MAX_SELECTED) throw ResumeDrafts.invalid("Choose at most " + MAX_SELECTED + " projects");
        var result = new LinkedHashSet<String>();
        for (String repository : repositories) {
            var candidate = repository == null || repository.length() > 160 ? null : candidates.get(key(repository));
            if (candidate == null || !candidate.eligible() || !result.add(candidate.key())) {
                throw ResumeDrafts.invalid("Choose distinct saved projects with confirmed contribution notes");
            }
        }
        return result;
    }

    static List<String> editableLines(List<String> lines, boolean approval) {
        if (lines == null || lines.size() > MAX_LINES) {
            throw ResumeDrafts.invalid("Provide at most " + MAX_LINES + " résumé lines");
        }
        int size = 0;
        boolean nonblank = false;
        for (String line : lines) {
            if (line == null || line.length() > MAX_LINE || !StandardCharsets.UTF_8.newEncoder().canEncode(line)
                    || line.codePoints().anyMatch(cp -> Character.isISOControl(cp) || cp == 0x2028 || cp == 0x2029)) {
                throw ResumeDrafts.invalid("Use single lines of at most " + MAX_LINE + " characters without control characters");
            }
            size += line.length();
            nonblank |= !clean(line).isEmpty();
        }
        if (size > MAX_TOTAL) throw ResumeDrafts.invalid("Résumé text exceeds " + MAX_TOTAL + " characters");
        if (approval && !nonblank) throw ResumeDrafts.invalid("Review at least one line before approving a PDF");
        return List.copyOf(lines); // No stripping, filtering, normalization, or reordering of reviewed lines.
    }

    private static Pattern phrase(String technology) {
        return Pattern.compile("(?<!" + TECH_CHAR + ")(?<!" + TECH_CHAR + "[.])" + Pattern.quote(key(technology))
                + "(?!" + TECH_CHAR + ")(?![.]" + TECH_CHAR + ")");
    }

    private static String foreground(Candidate project) {
        // Only reorder separately confirmed lines. Keep scope, qualifiers and metrics intact within each line.
        var lines = project.contribution().lines().map(StudioEngine::clean).filter(line -> !line.isEmpty()).toList();
        var relevant = project.evidence().stream().map(Evidence::technology).distinct().map(StudioEngine::phrase).toList();
        return String.join(" ", lines.stream().sorted(Comparator.comparing((String line) -> relevant.stream()
                .noneMatch(technology -> technology.matcher(key(line)).find()))).toList());
    }

    private static String bullet(String line) { return "- " + clean(line); }
    private static String clean(String line) { return SPACE.matcher(line).replaceAll(" ").strip(); }
    private static String key(String line) { return clean(line).toLowerCase(Locale.ROOT); }

    private static void section(List<String> target, String heading, List<String> lines) {
        if (lines.isEmpty()) return;
        if (!target.isEmpty()) target.add("");
        target.add(heading);
        target.addAll(lines);
    }
}
