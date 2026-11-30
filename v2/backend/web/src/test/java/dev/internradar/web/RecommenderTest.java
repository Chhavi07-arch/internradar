package dev.internradar.web;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RecommenderTest {
    private static final Instant NOW = Instant.parse("2026-11-28T12:00:00Z");

    @Test
    void developerRoleMatchesEngineerTitleThroughItsSpecificWord() {
        var backend = listing("Backend Engineer", "Bengaluru", 1);
        var frontend = listing("Front-end Engineer", "Bengaluru", 1);
        var ranked = Recommender.personalized(List.of(backend, frontend), prefs(List.of("Backend Developer")), NOW);
        assertThat(ranked).extracting(r -> r.listing().title()).containsExactly("Backend Engineer");
        assertThat(ranked.getFirst().reasons()).contains("Matches Backend Developer");
        assertThat(Recommender.personalized(List.of(frontend), prefs(List.of("Frontend")), NOW)).hasSize(1);
    }

    @Test
    void wholeWordMatchingAvoidsSubstringFalsePositives() {
        var java = listing("JavaScript Engineer", null, 1);
        assertThat(Recommender.personalized(List.of(java), prefs(List.of("Java")), NOW)).isEmpty();
    }

    @Test
    void descriptionMatchIsWeakerThanTitleMatch() {
        var inTitle = listing("Data Platform Engineer", null, 5);
        var inDescription = new Recommender.Listing(UUID.randomUUID(), "Software Engineer", "Acme", null,
                "https://example.test/d", "<p>Work with our <b>data</b> platform team</p>", NOW.minus(Duration.ofDays(1)),
                NOW.minus(Duration.ofDays(1)), true);
        var ranked = Recommender.personalized(List.of(inDescription, inTitle), prefs(List.of("Data")), NOW);
        assertThat(ranked).extracting(r -> r.listing().title()).containsExactly("Data Platform Engineer", "Software Engineer");
        assertThat(ranked.get(1).reasons()).contains("Mentions Data");
        assertThat(ranked.get(0).score()).isGreaterThan(ranked.get(1).score());
    }

    @Test
    void internshipTitlesAreBoosted() {
        var job = listing("Backend Engineer", null, 1);
        var intern = listing("Backend Engineering Intern", null, 1);
        var ranked = Recommender.personalized(List.of(job, intern), prefs(List.of("Backend")), NOW);
        assertThat(ranked.getFirst().listing()).isEqualTo(intern);
        assertThat(ranked.getFirst().internship()).isTrue();
        assertThat(ranked.getFirst().reasons()).contains("Internship");
        assertThat(Recommender.isInternship("Internal Tools Engineer")).isFalse();
        assertThat(Recommender.isInternship("Summer Internship 2027")).isTrue();
        assertThat(Recommender.isInternship("Graduate Trainee")).isTrue();
    }

    @Test
    void locationAliasesAndRemoteAreMatched() {
        var bengaluru = listing("Backend Engineer", "Bengaluru, Karnataka, India", 3);
        var gurugram = listing("Backend Engineer", "Gurugram", 3);
        var remote = listing("Backend Engineer", "Remote - India", 3);
        var elsewhere = listing("Backend Engineer", "Berlin", 3);
        var preferences = new Recommender.Preferences(List.of("Backend"), List.of("Bangalore", "gurgaon"), true);
        var ranked = Recommender.personalized(List.of(elsewhere, remote, gurugram, bengaluru), preferences, NOW);
        assertThat(ranked).extracting(Recommender.Ranked::listing)
                .containsExactlyInAnyOrder(bengaluru, gurugram, remote).doesNotContain(elsewhere);
        assertThat(Recommender.score(bengaluru, preferences, NOW).reasons()).contains("Bangalore");
        assertThat(Recommender.score(gurugram, preferences, NOW).reasons()).contains("gurgaon");
        assertThat(Recommender.score(remote, preferences, NOW).reasons()).contains("Remote-friendly");
        assertThat(Recommender.score(elsewhere, preferences, NOW).reasons())
                .containsExactly("Matches Backend", "Posted 3 days ago");
        assertThat(Recommender.score(bengaluru, preferences, NOW).score()).isBetween(0, 100);
    }

    @Test
    void preferredLocationsAreAHardFilterWithRemoteOnlyWhenRequested() {
        var bengaluru = listing("Backend Intern", "Bengaluru, India", 1);
        var remote = listing("Backend Intern", "Remote - India", 1);
        var unknown = listing("Backend Intern", null, 1);
        var pune = listing("Backend Intern", "Pune", 1);
        var all = List.of(bengaluru, remote, unknown, pune);
        var withRemote = new Recommender.Preferences(List.of("Backend"), List.of("Bengaluru"), true);
        var withoutRemote = new Recommender.Preferences(List.of("Backend"), List.of("Bengaluru"), false);
        var anywhere = new Recommender.Preferences(List.of("Backend"), List.of(), false);
        assertThat(Recommender.personalized(all, withRemote, NOW)).extracting(Recommender.Ranked::listing)
                .containsExactlyInAnyOrder(bengaluru, remote);
        assertThat(Recommender.personalized(all, withoutRemote, NOW)).extracting(Recommender.Ranked::listing)
                .containsExactly(bengaluru);
        assertThat(Recommender.personalized(all, anywhere, NOW)).hasSize(4);
    }

    @Test
    void remoteCountsOnlyWhenOpenToIndiaOrUnrestricted() {
        assertThat(Recommender.remoteFromIndia(listing("Backend Intern", "Remote", 0))).isFalse();
        assertThat(Recommender.remoteFromIndia(listing("Backend Intern", "Remote - India", 0))).isTrue();
        assertThat(Recommender.remoteFromIndia(listing("Backend Intern", "Remote (APAC)", 0))).isTrue();
        assertThat(Recommender.remoteFromIndia(listing("Backend Intern", "US-Remote", 0))).isFalse();
        assertThat(Recommender.remoteFromIndia(listing("Backend Intern", "Remote-Friendly, United States", 0))).isFalse();
        assertThat(Recommender.remoteFromIndia(listing("Remote Backend Intern", "San Francisco, CA", 0))).isFalse();
        assertThat(Recommender.remoteFromIndia(listing("Remote Backend Intern", null, 0))).isFalse();
        assertThat(Recommender.remoteFromIndia(listing("Backend Intern", "Bengaluru", 0))).isFalse();
    }

    @Test
    void delhiNcrExpandsToItsCitiesWithWholeWordMatching() {
        var gurgaon = listing("Backend Intern", "Gurgaon, Haryana", 1);
        var noida = listing("Backend Intern", "Noida", 1);
        var newDelhi = listing("Backend Intern", "New Delhi, India", 1);
        var faridabad = listing("Backend Intern", "Faridabad", 1);
        var ghaziabad = listing("Backend Intern", "Ghaziabad", 1);
        var mumbai = listing("Backend Intern", "Mumbai", 1);
        var all = List.of(gurgaon, noida, newDelhi, faridabad, ghaziabad, mumbai);
        for (String region : List.of("Delhi NCR", "NCR", "delhi-ncr")) {
            var preferences = new Recommender.Preferences(List.of("Backend"), List.of(region), false);
            assertThat(Recommender.personalized(all, preferences, NOW)).extracting(Recommender.Ranked::listing)
                    .containsExactlyInAnyOrder(gurgaon, noida, newDelhi, faridabad, ghaziabad);
            assertThat(Recommender.score(noida, preferences, NOW).reasons()).contains(region);
        }
    }

    @Test
    void indiaMatchesTheCountryOrAnyMajorIndianCity() {
        var bangalore = listing("Backend Intern", "Bangalore", 1);
        var trivandrum = listing("Backend Intern", "Trivandrum", 1);
        var country = listing("Backend Intern", "India", 1);
        var indore = listing("Backend Intern", "Indore, MP", 1);
        var indiana = listing("Backend Intern", "Indianapolis, Indiana", 1);
        var london = listing("Backend Intern", "London, UK", 1);
        var usRemote = listing("Backend Intern", "Remote - US", 1);
        var preferences = new Recommender.Preferences(List.of("Backend"), List.of("India"), false);
        assertThat(Recommender.personalized(List.of(bangalore, trivandrum, country, indore, indiana, london, usRemote),
                preferences, NOW)).extracting(Recommender.Ranked::listing)
                .containsExactlyInAnyOrder(bangalore, trivandrum, country, indore);
        // Remote rules are unchanged: an India-open remote role still qualifies only when remote is accepted.
        var withRemote = new Recommender.Preferences(List.of("Backend"), List.of("Pune"), true);
        assertThat(Recommender.withinPreferredPlaces(listing("Backend Intern", "Remote (APAC)", 1), withRemote)).isTrue();
        assertThat(Recommender.withinPreferredPlaces(usRemote, withRemote)).isFalse();
        assertThat(Recommender.placesWithin("Bangalore")).containsExactly("bengaluru");
    }

    @Test
    void matchesAreNotCappedToTheFeedLimit() {
        var listings = new java.util.ArrayList<Recommender.Listing>();
        for (int i = 0; i < 80; i++) listings.add(listing("Backend Intern " + i, "Pune", 0));
        listings.add(listing("Sales Intern", "Pune", 0));
        var preferences = new Recommender.Preferences(List.of("Backend"), List.of("Pune"), false);
        assertThat(Recommender.matches(listings, preferences, NOW)).hasSize(80);
        assertThat(Recommender.personalized(listings, preferences, NOW)).hasSize(Recommender.LIMIT);
    }

    @Test
    void personalizedFeedExcludesListingsMatchingNoRole() {
        var sales = listing("Sales Intern", "Bengaluru", 0);
        var ranked = Recommender.personalized(List.of(sales), prefs(List.of("Backend")), NOW);
        assertThat(ranked).isEmpty();
    }

    @Test
    void employmentOnlyAndGenericRoleChipsDoNotMatchUnrelatedInternships() {
        var marketing = listing("Marketing Internship", null, 0);
        var research = listing("AI Researcher Intern", null, 1);
        var researchJob = listing("AI Researcher", null, 1);
        var listings = List.of(marketing, research, researchJob);
        var interests = List.of("AI Researcher", "Internship", "Full-Time", "Engineer");
        assertThat(Recommender.personalized(listings, prefs(interests), NOW)).extracting(Recommender.Ranked::listing)
                .containsExactly(research);
        assertThat(Recommender.matches(listings, prefs(List.of("Summer Internships", "Apprenticeships", "Engineer")), NOW))
                .isEmpty();
        assertThat(Recommender.personalized(listings, prefs(List.of("Marketing Internship")), NOW))
                .extracting(Recommender.Ranked::listing).containsExactly(marketing);
    }

    @Test
    void seniorAndNontechnicalTitlesRequireExplicitTitleEvidence() {
        var senior = listing("Sr. Data Platform Engineer", null, 0);
        var unrelatedSenior = listing("Staff Software Engineer", null, 0, "Work on data platform systems");
        var marketing = listing("Data-Driven Marketing Internship", null, 0, "Build AI research tools");
        var recruiter = listing("Software Engineering Recruiter", null, 0, "Hiring software engineers and AI researchers");
        var relevant = listing("Data Platform Intern", null, 0);
        var listings = List.of(senior, unrelatedSenior, marketing, recruiter, relevant);
        assertThat(Recommender.personalized(listings, prefs(List.of("Data", "Software Engineer", "AI Researcher")), NOW))
                .extracting(Recommender.Ranked::listing).containsExactly(relevant);
        assertThat(Recommender.matches(listings, prefs(List.of("Senior Data Platform Engineer", "Marketing", "Recruiter")), NOW))
                .extracting(Recommender.Ranked::listing).containsExactlyInAnyOrder(senior, marketing, recruiter);
    }

    @Test
    void employmentPreferenceFiltersPersonalizedMatchesButNotSavedScoring() {
        var job = listing("Backend Engineer", null, 0, "Mentor our interns");
        var intern = listing("Backend Engineering Intern", null, 0);
        var listings = List.of(job, intern);
        var internships = new Recommender.Preferences(List.of("Backend"), List.of(), false, true);
        var any = new Recommender.Preferences(List.of("Backend", "Internship"), List.of(), false, false);
        assertThat(Recommender.personalized(listings, internships, NOW)).extracting(Recommender.Ranked::listing)
                .containsExactly(intern);
        assertThat(Recommender.matches(listings, internships, NOW)).extracting(Recommender.Ranked::listing)
                .containsExactly(intern);
        assertThat(Recommender.personalized(listings, any, NOW)).extracting(Recommender.Ranked::listing)
                .containsExactly(intern, job);
        assertThat(Recommender.score(job, internships, NOW).reasons()).contains("Matches Backend");
    }

    @Test
    void multipleRolesAreInterleavedSoOneRoleCannotCrowdOutAnother() {
        var listings = new java.util.ArrayList<Recommender.Listing>();
        for (int i = 0; i < 60; i++) listings.add(listing("Backend Engineering Intern " + i, null, 0));
        var design = listing("Product Design Intern", null, 20);
        var data = listing("Data Analyst", null, 25);
        listings.add(design);
        listings.add(data);
        var ranked = Recommender.personalized(listings, prefs(List.of("Backend", "Product Design", "Data")), NOW);
        assertThat(ranked).hasSize(Recommender.LIMIT);
        assertThat(ranked.subList(0, 3)).extracting(Recommender.Ranked::listing).contains(design, data);
        assertThat(ranked.getFirst().listing().title()).startsWith("Backend");
    }

    @Test
    void unpersonalizedFeedListsInternshipsFirstThenNewest() {
        var newJob = listing("Account Executive", null, 0);
        var oldIntern = listing("Marketing Intern", null, 10);
        var newIntern = listing("Software Intern", null, 1);
        var undated = new Recommender.Listing(UUID.randomUUID(), "Ops Intern", "Acme", null, "https://example.test/u",
                null, null, NOW.minus(Duration.ofDays(5)), true);
        var ranked = Recommender.recent(List.of(newJob, oldIntern, undated, newIntern), NOW);
        assertThat(ranked).extracting(Recommender.Ranked::listing).containsExactly(newIntern, undated, oldIntern, newJob);
        assertThat(ranked.getFirst().reasons()).containsExactly("Internship", "Recently posted");
        assertThat(ranked.getLast().reasons()).containsExactly("Recently posted");
        assertThat(Recommender.score(newJob, null, NOW).reasons()).containsExactly("Recently posted");
    }

    private static Recommender.Preferences prefs(List<String> roles) {
        return new Recommender.Preferences(roles, List.of(), false);
    }

    private static Recommender.Listing listing(String title, String location, int daysAgo) {
        return listing(title, location, daysAgo, null);
    }

    private static Recommender.Listing listing(String title, String location, int daysAgo, String description) {
        var posted = NOW.minus(Duration.ofDays(daysAgo));
        return new Recommender.Listing(UUID.randomUUID(), title, "Acme", location,
                "https://example.test/" + UUID.randomUUID(), description, posted, posted, true);
    }
}
