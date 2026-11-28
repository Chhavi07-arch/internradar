package dev.internradar.research;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NamesTest {
    @Test
    void normalizesCompanies() {
        assertEquals("sarvam ai", Names.normalizeCompany("Sarvam AI Pvt. Ltd."));
        assertEquals("humyn", Names.normalizeCompany("Humyn Labs"));
        assertEquals("observe ai", Names.normalizeCompany("Observe.AI"));
        assertEquals("ben and jerry", Names.normalizeCompany("The Ben & Jerry Company"));
        assertEquals("cafe", Names.normalizeCompany("Café"));
        assertEquals("labs", Names.normalizeCompany("Labs"));
        assertEquals("observe-ai", Names.companySlug("Observe.AI"));
    }

    @Test
    void guessesSlugs() {
        assertEquals(List.of("humyn", "humynai", "humyn-ai", "humynhq"), Names.slugCandidates("Humyn Labs"));
        assertEquals(List.of("soketai", "soket-ai", "soket"), Names.slugCandidates("Soket AI").subList(0, 3));
        assertEquals(List.of(), Names.slugCandidates("!!!"));
    }

    @Test
    void comparesCoreNames() {
        assertEquals("sarvam", Names.coreName("Jobs at Sarvam AI"));
        assertEquals("sarvam", Names.coreName("Sarvam Jobs"));
        assertEquals("sarvam", Names.coreName("SarvamAI"));
        assertEquals("cloudsek", Names.coreName("Jobs at CloudSEK"));
        assertEquals("slicepizza", Names.coreName("Slice Pizza Jobs"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Bengaluru", "Bangalore, Karnataka", "Gurgaon", "New Delhi; London", "India",
            "Remote", "Remote - India", "Remote (APAC)", "Remote, Asia", "Global Remote", "Anywhere", "Worldwide",
            "Fully Remote"})
    void countsRolesOpenToIndia(String location) {
        assertTrue(Names.openToIndia(posting(location, false)), location);
    }

    @ParameterizedTest
    @ValueSource(strings = {"US-Remote", "Remote - Europe", "Remote, United States", "San Francisco", "London",
            "Remote (Canada)"})
    void rejectsRolesClosedToIndia(String location) {
        assertFalse(Names.openToIndia(posting(location, location.toLowerCase().contains("remote"))), location);
    }

    @Test
    void remoteFlagWithoutRegionCountsButNotAForeignCity() {
        assertTrue(Names.openToIndia(posting(null, true)));
        assertFalse(Names.openToIndia(posting(null, false)));
        assertFalse(Names.openToIndia(posting("New York", true)));
    }

    private static Posting posting(String location, boolean remote) {
        return new Posting("1", "Engineer", location, "https://example.com/1", null, null, null, false, remote);
    }
}
