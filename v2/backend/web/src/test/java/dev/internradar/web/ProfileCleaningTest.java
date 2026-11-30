package dev.internradar.web;

import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProfileCleaningTest {
    @Test
    void legacyProfileJsonInfersEmploymentPreferenceWithoutRewritingRoles() {
        var json = JsonMapper.builder().build();
        var legacy = json.readValue("""
                {"status":"completed","roles":["AI Researcher","Internships"],"locations":[],"remote":false}
                """, StudentController.Profile.class);
        assertThat(legacy.employmentPreference()).isEqualTo("internships");
        assertThat(legacy.roles()).containsExactly("AI Researcher", "Internships");

        var specialized = json.readValue("""
                {"status":"completed","roles":["AI Researcher Intern"],"locations":[],"remote":false}
                """, StudentController.Profile.class);
        assertThat(specialized.employmentPreference()).isEqualTo("any");

        var explicit = new StudentController.Profile("completed", legacy.roles(), List.of(), false, null, "any");
        var reloaded = json.readValue(json.writeValueAsString(explicit), StudentController.Profile.class);
        assertThat(reloaded).isEqualTo(explicit);
    }

    @Test
    void rolesAreDeduplicatedCaseInsensitivelyKeepingTheFirst() {
        assertThat(StudentController.cleanRoles(List.of(" Backend Intern", "backend intern", "Data Analyst")))
                .containsExactly("Backend Intern", "Data Analyst");
    }

    @Test
    void locationsAreDeduplicatedThroughAliases() {
        assertThat(StudentController.cleanLocations(List.of("Bangalore", "Bengaluru", "gurgaon", "Gurugram,", "Pune")))
                .containsExactly("Bangalore", "gurgaon", "Pune");
    }

    @Test
    void remoteIsNotALocationAndLimitsStillApply() {
        assertThatThrownBy(() -> StudentController.cleanLocations(List.of("Pune", " REMOTE ")))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
        assertThatThrownBy(() -> StudentController.cleanRoles(Collections.nCopies(11, "Backend")))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> StudentController.cleanRoles(List.of("x".repeat(81))))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(StudentController.cleanLocations(List.of("Remote Sensing Lab, Pune"))).hasSize(1);
    }
}
