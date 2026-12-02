package dev.internradar.web;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Links and project notes explicitly saved by the student, not claims inferred from GitHub. */
record Portfolio(String githubUrl, String linkedInUrl, List<String> resumeLinks, List<Project> projects) {
    static final Portfolio EMPTY = new Portfolio(null, null, List.of(), List.of());
    private static final Pattern GITHUB_PROFILE = Pattern.compile("/([A-Za-z0-9]+(?:-[A-Za-z0-9]+)*)/?");
    private static final Pattern LINKEDIN_PROFILE = Pattern.compile("/in/[\\p{L}\\p{N}_-]+/?");
    private static final int MAX_LINK = 2048;

    record Project(String repository, String url, Boolean fork, String contribution, List<String> technologies) {}

    static Portfolio checked(Portfolio input) {
        String github = input.githubUrl == null || input.githubUrl.isBlank() ? null
                : "https://github.com/" + githubLogin(input.githubUrl);
        String linkedin = linkedin(input.linkedInUrl);
        var links = checkedList(input.resumeLinks, 10, "resumeLinks").stream()
                .map(link -> webUrl(link, "Each résumé link")).toList();
        var projects = checkedList(input.projects, 30, "projects").stream().map(project -> {
            if (project == null || project.fork == null) throw invalid("Each project needs a fork boolean");
            return new Project(text(project.repository, 160, "Project repository", false, false),
                    webUrl(project.url, "Project link"), project.fork,
                    text(project.contribution, 2000, "Project contribution", true, true),
                    checkedList(project.technologies, 20, "technologies").stream()
                            .map(tech -> text(tech, 80, "Technology", false, false)).toList());
        }).toList();
        return new Portfolio(github, linkedin, links, projects);
    }

    static String githubLogin(String value) {
        var uri = profileUri(value, "github.com", "GitHub");
        var match = GITHUB_PROFILE.matcher(uri.getRawPath());
        if (!match.matches() || match.group(1).length() > 39 || uri.getRawQuery() != null
                || uri.getRawFragment() != null) {
            throw invalid("Use a GitHub profile URL such as https://github.com/octocat");
        }
        return match.group(1);
    }

    private static String linkedin(String value) {
        if (value == null || value.isBlank()) return null;
        var uri = profileUri(value, "linkedin.com", "LinkedIn");
        if (!LINKEDIN_PROFILE.matcher(uri.getPath()).matches() || uri.getRawPath().contains("%2F")
                || uri.getRawPath().contains("%2f")) {
            throw invalid("Use a LinkedIn profile URL such as https://www.linkedin.com/in/your-name");
        }
        String path = uri.getRawPath();
        return "https://www.linkedin.com" + (path.endsWith("/") ? path.substring(0, path.length() - 1) : path);
    }

    private static URI profileUri(String value, String host, String label) {
        var uri = URI.create(webUrl(value, label + " link"));
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getPort() != -1
                || !(host.equalsIgnoreCase(uri.getHost()) || ("www." + host).equalsIgnoreCase(uri.getHost()))) {
            throw invalid("Use an HTTPS " + label + " profile URL");
        }
        return uri;
    }

    private static String webUrl(String value, String label) {
        var url = Links.http(text(value, MAX_LINK, label, false, false));
        if (url == null) throw invalid(label + " must be an HTTP or HTTPS URL without credentials");
        return url;
    }

    private static String text(String value, int max, String label, boolean blank, boolean multiline) {
        if (value == null || value.length() > max || (!blank && value.isBlank())
                || !StandardCharsets.UTF_8.newEncoder().canEncode(value)
                || value.codePoints().anyMatch(cp -> Character.isISOControl(cp)
                        && !(multiline && (cp == '\n' || cp == '\r' || cp == '\t')))) {
            throw invalid(label + " must be " + (blank ? "text" : "nonblank text") + " of at most " + max + " characters");
        }
        return value.strip();
    }

    private static <T> List<T> checkedList(List<T> value, int max, String label) {
        if (value == null || value.size() > max) throw invalid(label + " must be an array of at most " + max + " items");
        return value;
    }

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
