package dev.internradar.research;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a funding-news headline into a structured deal, without an LLM. Ported from the legacy
 * {@code headlines.py}. Indian startup outlets write funding headlines in a few stable shapes:
 * "Physical AI startup Humyn Labs raises $47 Mn", "IvyCap Ventures leads $11 Mn Series B round in
 * robotics company Botsync", "Recove Ventures Nets ₹56 Cr". Fund closes, stake sales and "to raise"
 * rumours are rejected.
 */
final class HeadlineParser {
    /** Approximate; amounts are for ranking, not accounting. */
    static final double INR_PER_USD = 88.0;

    private static final int CI = Pattern.CASE_INSENSITIVE;
    private static final String RAISE_VERBS = "raises|raised|bags|secures|nets|gets|receives|picks up|lands|mops up";
    private static final Pattern RAISES = Pattern.compile(
            "^(?<subject>.+?)\\s+(?:" + RAISE_VERBS + ")\\s+(?<rest>.+)$", CI);
    private static final Pattern LEADS = Pattern.compile(
            "^(?<lead>.+?)\\s+(?:leads|co-leads)\\s+(?<rest>.+?)\\s+(?:round\\s+)?in\\s+(?<subject>.+)$", CI);
    // Not a startup raising money: VC funds closing, secondary sales, IPOs, rumours.
    private static final Pattern NOT_A_ROUND = Pattern.compile(
            "\\b(to raise|in talks|plans? to|set to|eyes|looking to|first close|final close|"
                    + "fund\\b(?!ing)|stake|ipo|block deal|acquires|acquisition|revenue|loss|"
                    // Weekly roundups and corporate debt are not one startup's round.
                    + "this week|weekly|round-?up|startups raised|bonds?|debentures?|ncds?|anchor investors?)", CI);
    // Words that end a description of the company ("AI video startup Lemonpeel").
    private static final Pattern DESCRIPTOR = Pattern.compile(
            "^.*\\b(?:startup|start-up|company|platform|brand|firm|app|maker|player|provider|unicorn|based)\\s+", CI);
    private static final Pattern BACKED = Pattern.compile(
            "^.*\\S-(?:backed|based|first|led|owned|focused|founded)\\s+", CI);
    private static final Pattern NAME_WORD = Pattern.compile("[\\p{Lu}\\p{N}.&][\\p{L}\\p{N}.&'’-]*");
    private static final Pattern USD = Pattern.compile(
            "(?:\\$|USD\\s?)\\s?(\\d[\\d,]*(?:\\.\\d+)?)\\s?(mn|m|million|bn|b|billion|k)\\b", CI);
    private static final Pattern INR = Pattern.compile(
            "(?:Rs\\.?|INR|₹)\\s?(\\d[\\d,]*(?:\\.\\d+)?)\\s?(cr|crore|lakh|l)\\b", CI);
    private static final Pattern ROUND = Pattern.compile(
            "\\b(pre-seed|seed|pre-series [a-h]|series [a-h]\\d?|bridge|angel|venture debt)\\b", CI);
    private static final Pattern LED_BY = Pattern.compile(
            "\\bled by\\s+(?<lead>.+?)(?=\\s+(?:to|for|as|at|with)\\b|[,;]|$)", CI);
    // Investor names start with a capital; the rest is case-insensitive because Inc42 Title-Cases headlines.
    private static final Pattern FROM = Pattern.compile(
            "\\b(?i:from)\\s+(?<lead>[A-Z].+?)(?=\\s+(?i:to|for|as|at|with)\\b|[,;]|$)");
    private static final Pattern TECH = Pattern.compile(
            "\\b(ai|tech|deeptech|spacetech|fintech|saas|software|robot\\w*|platform|app|data|cloud|"
                    + "cyber\\w*|devtools?|developer\\w*|automation|semiconductor\\w*|edtech|healthtech|"
                    + "insurtech|agritech|quantum|llm|ml|analytics|agent\\w*|gpu|chip\\w*|api)\\b", CI);
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\p{Z}]+");

    /** Sector labels, each derived only from words in the headline. */
    private static final Map<String, Pattern> SECTORS = sectors();

    private static final Map<String, Double> USD_UNITS = Map.of(
            "k", 1e3, "m", 1e6, "mn", 1e6, "million", 1e6, "b", 1e9, "bn", 1e9, "billion", 1e9);
    private static final Map<String, Double> INR_UNITS = Map.of("cr", 1e7, "crore", 1e7, "lakh", 1e5, "l", 1e5);

    record Amount(String text, double usd) {}

    record Deal(String company, String amountText, Long amountUsd, String round, String leadInvestors,
                boolean tech, List<String> sectors) {}

    private HeadlineParser() {}

    private static Map<String, Pattern> sectors() {
        var sectors = new LinkedHashMap<String, String>();
        sectors.put("AI", "ai|genai|gen ai|llms?|ml|machine learning|artificial intelligence|agentic|ai agents?|gpus?|deeptech");
        sectors.put("Fintech", "fintech|lending|lender|payments?|neobank|insurtech|wealthtech|banking|credit|upi|nbfc");
        sectors.put("SaaS", "saas|software|b2b software|cloud");
        sectors.put("DevTools", "devtools?|developers?|developer tools|apis?|open[- ]source|observability");
        sectors.put("Robotics", "robot\\w*|drones?|automation");
        sectors.put("Climate", "climate\\w*|cleantech|climatetech|ev|evs|electric vehicles?|solar|batter(?:y|ies)|carbon|"
                + "recycling|renewables?|energy");
        sectors.put("Health", "healthtech|health\\w*|medtech|biotech|diagnostics?|clinics?|pharma\\w*|hospitals?");
        sectors.put("Security", "cyber\\w*|security|infosec");
        sectors.put("EdTech", "edtech|education\\w*|upskilling|schools?");
        sectors.put("Commerce", "e-?commerce|commerce|d2c|retail|marketplace|quick commerce");
        sectors.put("SpaceTech", "spacetech|space tech|satellites?|rockets?");
        sectors.put("Agritech", "agritech|agtech|agri\\w*|farm\\w*");
        sectors.put("Semiconductors", "semiconductor\\w*|chips?|chipmaker");
        var compiled = new LinkedHashMap<String, Pattern>();
        sectors.forEach((label, words) -> compiled.put(label, Pattern.compile("\\b(?:" + words + ")\\b", CI)));
        return Collections.unmodifiableMap(compiled);
    }

    static String collapse(String text) {
        return WHITESPACE.matcher(text).replaceAll(" ").strip();
    }

    static Amount parseAmount(String text) {
        Matcher usd = USD.matcher(text);
        if (usd.find()) {
            return new Amount(usd.group(0), number(usd.group(1)) * USD_UNITS.get(usd.group(2).toLowerCase(Locale.ROOT)));
        }
        Matcher inr = INR.matcher(text);
        if (inr.find()) {
            return new Amount(inr.group(0),
                    number(inr.group(1)) * INR_UNITS.get(inr.group(2).toLowerCase(Locale.ROOT)) / INR_PER_USD);
        }
        return null;
    }

    static String cleanCompany(String subject) {
        String[] parts = subject.split("[:?|,]", -1); // "Exclusive: X", "Can AI run a factory? X", "Long bootstrapped, X"
        String company = parts[parts.length - 1];
        // "Ex-TVF director's AI video startup X", "IIT Kharagpur batchmates' X"
        parts = company.split("(?:['’]s|s['’])\\s+", -1);
        company = parts[parts.length - 1];
        company = DESCRIPTOR.matcher(company).replaceFirst("");
        company = BACKED.matcher(company).replaceFirst(""); // "Angel One-backed X", "Hindi-first edtech X"
        return strip(trailingName(company), " '\"‘’“”-");
    }

    /**
     * The company name is the trailing run of capitalized words ("edtech Vidyakul" → "Vidyakul",
     * "Ahmedabad recycler NEPRA" → "NEPRA"); an all-lowercase brand such as "altM" is kept whole.
     */
    private static String trailingName(String text) {
        var words = text.strip().split("\\s+");
        int start = words.length;
        while (start > 0 && NAME_WORD.matcher(words[start - 1]).matches()) start--;
        return start == words.length ? text : String.join(" ", java.util.Arrays.copyOfRange(words, start, words.length));
    }

    static List<String> sectorsOf(String headline) {
        var labels = new ArrayList<String>();
        SECTORS.forEach((label, pattern) -> {
            if (pattern.matcher(headline).find()) {
                labels.add(label);
            }
        });
        return List.copyOf(labels);
    }

    static Deal parse(String headline) {
        String title = collapse(headline); // some feeds pad titles with \r\n
        if (NOT_A_ROUND.matcher(title).find()) {
            return null;
        }
        String subject;
        String rest;
        String lead;
        Matcher leads = LEADS.matcher(title);
        Matcher raises = RAISES.matcher(title);
        if (leads.matches()) {
            subject = leads.group("subject");
            lead = leads.group("lead");
            rest = leads.group("rest");
        } else if (raises.matches()) {
            subject = raises.group("subject");
            rest = raises.group("rest");
            Matcher ledBy = LED_BY.matcher(rest);
            Matcher from = FROM.matcher(rest);
            lead = ledBy.find() ? ledBy.group("lead") : from.find() ? from.group("lead") : null;
        } else {
            return null;
        }

        Amount amount = parseAmount(rest);
        String company = cleanCompany(subject);
        if (amount == null || company.isEmpty()) {
            return null;
        }
        Matcher round = ROUND.matcher(title);
        long usd = Math.round(amount.usd());
        return new Deal(company, amount.text(), usd == 0 ? null : usd,
                round.find() ? titleCase(round.group(1)) : null,
                lead == null || lead.isBlank() ? null : lead.strip(),
                TECH.matcher(title).find(), sectorsOf(title));
    }

    private static double number(String text) {
        return Double.parseDouble(text.replace(",", ""));
    }

    /** Python's {@code str.title()}: upper-case a letter that follows a non-letter. */
    static String titleCase(String text) {
        var out = new StringBuilder(text.length());
        boolean previousLetter = false;
        for (char c : text.toCharArray()) {
            out.append(previousLetter ? Character.toLowerCase(c) : Character.toUpperCase(c));
            previousLetter = Character.isLetter(c);
        }
        return out.toString();
    }

    private static String strip(String text, String chars) {
        int start = 0;
        int end = text.length();
        while (start < end && chars.indexOf(text.charAt(start)) >= 0) start++;
        while (end > start && chars.indexOf(text.charAt(end - 1)) >= 0) end--;
        return text.substring(start, end);
    }
}
