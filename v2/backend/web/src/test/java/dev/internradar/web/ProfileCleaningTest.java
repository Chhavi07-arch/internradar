package dev.internradar.web;

import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProfileCleaningTest {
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
