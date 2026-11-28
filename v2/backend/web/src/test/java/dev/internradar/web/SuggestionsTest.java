package dev.internradar.web;

import java.util.List;
import org.junit.jupiter.api.Test;

import static dev.internradar.web.Suggestions.Counted;
import static dev.internradar.web.Suggestions.Field;
import static org.assertj.core.api.Assertions.assertThat;

class SuggestionsTest {
    @Test
    void rolePhrasesDropSeniorityLevelsAndLocationsAndNeedTwoListings() {
        assertThat(Suggestions.rolePhrase("Senior Backend Engineer II - Bengaluru")).isEqualTo("Backend Engineer");
        assertThat(Suggestions.rolePhrase("Software Engineer Intern (Summer 2027)")).isEqualTo("Software Engineer Intern");
        assertThat(Suggestions.rolePhrase("Backend Engineer, Payments")).isEqualTo("Backend Engineer");
        assertThat(Suggestions.rolePhrase("Data Analyst Hyderabad")).isEqualTo("Data Analyst");
        assertThat(Suggestions.rolePhrase("UI/UX Designer Intern")).isEqualTo("UI/UX Designer Intern");
        assertThat(Suggestions.rolePhrase("Intern")).isNull();
        var phrases = Suggestions.rolePhrases(List.of(new Counted("Sr. Platform Engineer", 1),
                new Counted("Platform Engineer - Remote", 2), new Counted("Rare Quokka Wrangler", 1)));
        assertThat(phrases).containsExactly(new Counted("Platform Engineer", 3));
    }

    @Test
    void rolesRankCuratedFirstThenByCountAndMatchWordPrefixes() {
        var catalogue = List.of(new Counted("Data Platform Engineer", 9), new Counted("Data Platform Engineer", 9),
                new Counted("Data Analyst Intern", 4), new Counted("Data Analyst Intern", 4));
        var result = Suggestions.suggest(Field.ROLES, "data", catalogue);
        assertThat(result.getFirst().value()).isEqualTo("Data Analyst Intern");
        assertThat(result.getFirst().origin()).isEqualTo("curated");
        assertThat(result.getFirst().count()).isEqualTo(8);
        assertThat(result).extracting(Suggestions.Suggestion::origin).containsSubsequence("curated", "catalogue");
        assertThat(result.getLast().value()).isEqualTo("Data Platform Engineer");
        assertThat(result.getLast().count()).isEqualTo(18);
        assertThat(result).allSatisfy(s -> assertThat(s.value().toLowerCase()).containsPattern("(^|\\W)data"));
        // A later word also matches, case-insensitively.
        assertThat(Suggestions.suggest(Field.ROLES, "ENGINEER INT", List.of()))
                .extracting(Suggestions.Suggestion::value).contains("Software Engineer Intern", "AI Engineer Intern");
        assertThat(Suggestions.suggest(Field.ROLES, "", List.of())).hasSize(Suggestions.LIMIT)
                .allSatisfy(s -> assertThat(s.origin()).isEqualTo("curated"));
        assertThat(Suggestions.matches("full stack developer intern", "stack")).isTrue();
        assertThat(Suggestions.matches("backend developer", "end")).isFalse();
    }

    @Test
    void locationsAreSplitCanonicalizedAndNeverRemote() {
        var catalogue = List.of(new Counted("Bangalore, Karnataka, India", 5), new Counted("Bengaluru", 2),
                new Counted("Remote - India", 3), new Counted("Gurgaon / Noida", 1), new Counted("Trivandrum", 1),
                new Counted("Hybrid", 4), new Counted("NCR", 2));
        var names = Suggestions.locationNames(catalogue);
        assertThat(names).contains(new Counted("Bengaluru", 7), new Counted("India", 8), new Counted("Gurugram", 1),
                new Counted("Noida", 1), new Counted("Thiruvananthapuram", 1), new Counted("Karnataka", 5),
                new Counted("Delhi NCR", 2));
        assertThat(names).extracting(Counted::value).doesNotContain("Bangalore", "Remote", "Hybrid", "Remote - India");

        var bengaluru = Suggestions.suggest(Field.LOCATIONS, "ben", catalogue);
        assertThat(bengaluru).extracting(Suggestions.Suggestion::value).containsExactly("Bengaluru");
        assertThat(bengaluru.getFirst().count()).isEqualTo(7);
        // An alias query finds the canonical name.
        assertThat(Suggestions.suggest(Field.LOCATIONS, "bangalore", catalogue))
                .extracting(Suggestions.Suggestion::value).containsExactly("Bengaluru");
        assertThat(Suggestions.suggest(Field.LOCATIONS, "remote", catalogue)).isEmpty();
        var ncr = Suggestions.suggest(Field.LOCATIONS, "ncr", catalogue);
        assertThat(ncr).extracting(Suggestions.Suggestion::value).containsExactly("Delhi NCR");
        assertThat(ncr.getFirst().count()).isEqualTo(2);
        var top = Suggestions.suggest(Field.LOCATIONS, "", catalogue);
        assertThat(top).hasSize(Suggestions.LIMIT);
        assertThat(top.getFirst().value()).isEqualTo("India");
        assertThat(top).extracting(Suggestions.Suggestion::value).doesNotHaveDuplicates().doesNotContain("Remote");
    }

    @Test
    void fieldMustBeRolesOrLocations() {
        assertThat(Field.parse("roles")).isEqualTo(Field.ROLES);
        assertThat(Field.parse("locations")).isEqualTo(Field.LOCATIONS);
        assertThat(Field.parse("Roles")).isNull();
        assertThat(Field.parse(null)).isNull();
    }
}
