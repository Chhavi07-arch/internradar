package dev.internradar.web;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/** Public URLs derived from catalogue data. Only http(s) URLs are ever returned to the browser. */
final class Links {
    private static final Pattern SLUG = Pattern.compile("^[a-z0-9][a-z0-9_-]{0,127}$");

    private Links() {}

    /** The value itself when it is an absolute http(s) URL with a host, otherwise null. */
    static String http(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            var uri = URI.create(value.strip());
            var scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!(scheme.equals("http") || scheme.equals("https")) || uri.getHost() == null
                    || uri.getUserInfo() != null) {
                return null;
            }
            return value.strip();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The public job-board page for a Greenhouse, Lever or Ashby board, or null for anything else. */
    static String board(String kind, String slug) {
        if (kind == null || slug == null || !SLUG.matcher(slug).matches()) return null;
        return switch (kind) {
            case "ashby" -> "https://jobs.ashbyhq.com/" + slug;
            case "greenhouse" -> "https://job-boards.greenhouse.io/" + slug;
            case "lever" -> "https://jobs.lever.co/" + slug;
            default -> null;
        };
    }

    /** scheme://host of an http(s) URL, e.g. a feed's public site, or null. */
    static String origin(String value) {
        var url = http(value);
        if (url == null) return null;
        var uri = URI.create(url);
        return uri.getScheme().toLowerCase(Locale.ROOT) + "://" + uri.getHost().toLowerCase(Locale.ROOT)
                + (uri.getPort() >= 0 ? ":" + uri.getPort() : "");
    }

    static String host(String value) {
        var url = http(value);
        if (url == null) return null;
        var host = URI.create(url).getHost().toLowerCase(Locale.ROOT);
        return host.startsWith("www.") ? host.substring(4) : host;
    }
}
