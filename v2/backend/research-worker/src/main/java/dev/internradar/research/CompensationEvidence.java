package dev.internradar.research;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.TextNode;
import org.jsoup.parser.Parser;
import org.jsoup.select.NodeTraversor;
import tools.jackson.databind.JsonNode;

/** Bounded, job-local evidence. Optional pay metadata never makes a board snapshot incomplete. */
final class CompensationEvidence {
    private static final int MAX_ITEMS = 6;
    private static final int MAX_LENGTH = 240;
    private static final Pattern SPACE = Pattern.compile("(?U)\\s+");
    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");
    private static final Pattern PERIOD = Pattern.compile("(?i)(?:\\d{1,3} )?[a-z]+(?:[ -][a-z]+){0,2}");
    private static final String PAY = "(?:base (?:salary|pay|compensation)|salary(?: range)?|pay(?: range| rate)?|compensation(?: range)?|stipend|hourly (?:rate|pay)|monthly stipend)";
    private static final Pattern LABEL = Pattern.compile("(?i)^(?:(?:the |our )?(?:expected |anticipated |starting )?)" + PAY + "(?:\\s*(?::|[-–—])|\\s+(?:for this (?:position|role|internship) is|is|of)\\b)");
    private static final String CURRENCY_TEXT = "(?:\\p{Sc}|(?i:Rs\\.?\\s*)|(?i:USD|CAD|AUD|NZD|SGD|HKD|GBP|EUR|INR|JPY|CHF|CNY|AED)\\s*)";
    private static final String NUMBER = "\\d[\\d,.]*(?:\\s?(?i:k|lakh|lac|crore))?";
    private static final Pattern MONEY = Pattern.compile(CURRENCY_TEXT + "\\s*" + NUMBER
            + "|" + NUMBER + "\\s*(?:" + CURRENCY_TEXT + "|(?i:LPA)\\b)");
    private static final Pattern UNPAID = Pattern.compile("(?i)^(?:(?:this is an? )?unpaid (?:internship|position|role)[.!]?$|unpaid[.!]?$|no stipend(?: (?:is )?(?:offered|provided|paid|available))?[.!]?$)");
    private static final Pattern PAY_VALUE = Pattern.compile("(?i)^(?:approximately |approx\\.? |up to |from |between |starting at |ranging from )?(?:" + CURRENCY_TEXT + "\\s*\\d|\\d)");
    private static final String PAY_PERIOD = "\\s*(?:/\\s*|per\\s+)(?:hour|hr|day|week|wk|month|mo|year|yr|annum)\\.?$";
    private static final Pattern PURE_AMOUNT = Pattern.compile("(?i)^(?:" + CURRENCY_TEXT + "\\s*" + NUMBER + "|" + NUMBER
            + "\\s*" + CURRENCY_TEXT + ")(?:\\s*(?:[-–—]| to )\\s*(?:" + CURRENCY_TEXT + "\\s*)?" + NUMBER
            + "(?:\\s*" + CURRENCY_TEXT + ")?)?" + PAY_PERIOD);
    private static final Pattern UNDENOMINATED_RATE = Pattern.compile("(?i)^" + NUMBER
            + "(?:\\s*(?:[-–—]| to )\\s*" + NUMBER + ")?" + PAY_PERIOD);

    private CompensationEvidence() {}

    static List<String> ashby(JsonNode job, String description) {
        var evidence = new LinkedHashSet<String>();
        var compensation = job.path("compensation"); // Never use a top-level board value.
        var tiers = compensation.path("compensationTiers");
        if (tiers.isArray()) {
            for (var tier : tiers) {
                if (evidence.size() >= MAX_ITEMS) break;
                String title = concise(text(tier, "title"));
                if (!ashbyComponents(evidence, tier.path("components"), title)) {
                    add(evidence, qualify(title, text(tier, "tierSummary")));
                }
            }
        }
        if (evidence.isEmpty()) ashbyComponents(evidence, compensation.path("summaryComponents"), null);
        if (evidence.isEmpty()) add(evidence, text(compensation, "compensationTierSummary"));
        if (evidence.isEmpty()) add(evidence, text(compensation, "scrapeableCompensationSalarySummary"));
        if (evidence.isEmpty()) addLines(evidence, description != null ? description : htmlLines(text(job, "descriptionHtml")), false);
        return List.copyOf(evidence);
    }

    static List<String> lever(JsonNode job, String description) {
        var evidence = new LinkedHashSet<String>();
        var salary = job.path("salaryRange");
        add(evidence, amount(salary, "currency", "min", "max", false));
        if (evidence.isEmpty()) {
            String salaryText = text(job, "salaryDescriptionPlain");
            addLines(evidence, salaryText != null ? salaryText : htmlLines(text(job, "salaryDescription")), true);
        }
        if (evidence.isEmpty()) addLines(evidence, description != null ? description : htmlLines(text(job, "description")), false);
        return List.copyOf(evidence);
    }

    static List<String> greenhouse(String content) {
        var evidence = new LinkedHashSet<String>();
        addLines(evidence, htmlLines(content), false);
        return List.copyOf(evidence);
    }

    private static boolean ashbyComponents(LinkedHashSet<String> target, JsonNode components, String title) {
        if (!components.isArray()) return false;
        boolean found = false;
        for (var component : components) {
            if (target.size() >= MAX_ITEMS) break;
            String type = text(component, "compensationType");
            boolean equity = "EquityPercentage".equals(type);
            String value = amount(component, "currencyCode", "minValue", "maxValue", equity);
            String label = switch (type == null ? "" : type) {
                case "EquityPercentage", "Equity" -> "Equity";
                case "Bonus" -> "Bonus";
                case "Commission" -> "Commission";
                default -> null;
            };
            if (value == null) value = text(component, "summary");
            else value = qualify(label, value);
            String display = concise(qualify(title, value));
            if (display != null) {
                target.add(display);
                found = true;
            }
        }
        return found;
    }

    private static String amount(JsonNode range, String currencyField, String minField, String maxField, boolean equity) {
        String currency = concise(text(range, currencyField));
        if (!equity && (currency == null || !CURRENCY.matcher(currency).matches())) return null;
        var minNode = range.path(minField);
        var maxNode = range.path(maxField);
        var min = bound(minNode);
        var max = bound(maxNode);
        if ((!minNode.isMissingNode() && !minNode.isNull() && min == null)
                || (!maxNode.isMissingNode() && !maxNode.isNull() && max == null)
                || (min == null && max == null) || (min != null && max != null && min.compareTo(max) > 0)) return null;
        String value;
        if (min == null) value = "Up to " + denomination(currency, max, equity);
        else if (max == null) value = "From " + denomination(currency, min, equity);
        else if (min.compareTo(max) == 0) value = denomination(currency, min, equity);
        else value = denomination(currency, min, equity) + "–" + max.toPlainString() + (equity ? "%" : "");
        String interval = concise(text(range, "interval"));
        if (interval != null && !"NONE".equalsIgnoreCase(interval) && PERIOD.matcher(interval).matches()) {
            value += " / " + interval.toLowerCase(Locale.ROOT);
        }
        return value;
    }

    private static String denomination(String currency, BigDecimal amount, boolean equity) {
        return equity ? amount.toPlainString() + "%" : currency + " " + amount.toPlainString();
    }

    private static BigDecimal bound(JsonNode node) {
        if (!node.isNumber()) return null;
        BigDecimal number = node.decimalValue();
        if (number.signum() < 0 || number.precision() > 32 || Math.abs((long) number.scale()) > 32) return null;
        return number.stripTrailingZeros();
    }

    private static void addLines(LinkedHashSet<String> target, String description, boolean payField) {
        if (description == null) return;
        String pendingLabel = null;
        for (String raw : description.split("\\R")) {
            if (target.size() >= MAX_ITEMS) break;
            if (raw.isBlank()) continue;
            String line = concise(raw);
            if (line == null) {
                pendingLabel = null;
                continue;
            }
            // Ignore generic statements such as "competitive salary", an employer's budget, or years of experience.
            var label = LABEL.matcher(line);
            boolean hasLabel = label.find();
            String value = hasLabel ? line.substring(label.end()).stripLeading() : line;
            if (UNPAID.matcher(value).find() || ((payField || hasLabel || pendingLabel != null)
                    && ((PAY_VALUE.matcher(value).find() && MONEY.matcher(value).find())
                        || UNDENOMINATED_RATE.matcher(value).matches())) || PURE_AMOUNT.matcher(line).matches()) {
                add(target, pendingLabel != null && line.equals(value) ? qualify(pendingLabel, line) : line);
            }
            pendingLabel = line.matches("(?i)^" + PAY + "\\s*:?$") ? line.replaceFirst(":$", "") : null;
        }
    }

    private static String htmlLines(String html) {
        if (html == null || html.isBlank()) return null;
        // Greenhouse JSON also commonly contains an escaped HTML fragment.
        if (html.stripLeading().startsWith("&lt;")) html = Parser.unescapeEntities(html, false);
        var out = new StringBuilder();
        NodeTraversor.traverse((node, depth) -> {
            if (node instanceof TextNode text) out.append(text.getWholeText());
            else if (node instanceof Element element && (element.tag().isBlock() || element.normalName().equals("br"))) {
                out.append('\n');
            }
        }, Jsoup.parseBodyFragment(html).body());
        return out.toString();
    }

    private static String text(JsonNode parent, String field) {
        var value = parent.path(field);
        return value.isTextual() ? value.asString() : null;
    }

    private static void add(LinkedHashSet<String> target, String value) {
        String snippet = concise(value);
        if (snippet != null && target.size() < MAX_ITEMS) target.add(snippet);
    }

    private static String qualify(String label, String value) {
        if (value == null || label == null) return value;
        return label + ": " + value;
    }

    private static String concise(String value) {
        if (value == null || value.indexOf('\0') >= 0) return null;
        String result = SPACE.matcher(value).replaceAll(" ").strip();
        return result.isEmpty() || result.length() > MAX_LENGTH ? null : result;
    }
}
