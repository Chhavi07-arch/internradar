package dev.internradar.web;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api")
class StudentController {
    static final String INTERNSHIPS = "internships";
    static final String ANY_EMPLOYMENT = "any";
    private static final Profile SKIPPED = new Profile("skipped", List.of(), List.of(), false, null, ANY_EMPLOYMENT);
    private final JdbcClient jdbc;
    private final JsonMapper json = JsonMapper.builder().build();
    private final ObjectProvider<ClientRegistrationRepository> registrations;
    private final StudentAccounts accounts;

    StudentController(JdbcClient jdbc, ObjectProvider<ClientRegistrationRepository> registrations,
            StudentAccounts accounts) {
        this.jdbc = jdbc;
        this.registrations = registrations;
        this.accounts = accounts;
    }

    @GetMapping("/session")
    Session session(@AuthenticationPrincipal OidcUser user) {
        var registration = registrations.getIfAvailable();
        boolean available = registration != null && registration.findByRegistrationId("google") != null;
        return user == null ? new Session(false, available, null, null)
                : new Session(true, available, user.getFullName(), user.getEmail());
    }

    @GetMapping("/csrf")
    Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    @GetMapping("/profile")
    Profile getProfile(@AuthenticationPrincipal OidcUser user) {
        return read(account(user));
    }

    @PutMapping("/profile")
    Profile updateProfile(@AuthenticationPrincipal OidcUser user, @RequestBody Preferences preferences) {
        var roles = cleanRoles(preferences.roles());
        var locations = cleanLocations(preferences.locations());
        var year = preferences.graduationYear();
        var employment = preferences.employmentPreference();
        if (roles.isEmpty() || (year != null && (year < 2000 || year > 2100))
                || (employment != null && !INTERNSHIPS.equals(employment) && !ANY_EMPLOYMENT.equals(employment))) {
            throw badPreferences();
        }
        var profile = new Profile("completed", roles, locations, preferences.remote(), year, employment);
        jdbc.sql("""
                INSERT INTO app.profiles (account_id, document) VALUES (:id, CAST(:profile AS jsonb))
                ON CONFLICT (account_id) DO UPDATE SET document = excluded.document, updated_at = now()
                """).param("id", account(user)).param("profile", json.writeValueAsString(profile)).update();
        return profile;
    }

    @PostMapping("/profile/skip")
    Profile skipProfile(@AuthenticationPrincipal OidcUser user) {
        UUID id = account(user);
        jdbc.sql("""
                INSERT INTO app.profiles (account_id, document) VALUES (:id, CAST(:profile AS jsonb))
                ON CONFLICT (account_id) DO NOTHING
                """).param("id", id).param("profile", json.writeValueAsString(SKIPPED)).update();
        return read(id);
    }

    private Profile read(UUID id) {
        return accounts.profile(id);
    }

    private UUID account(OidcUser user) {
        return accounts.account(user);
    }

    /** Roles de-duplicated case-insensitively. */
    static List<String> cleanRoles(List<String> values) {
        return clean(values, value -> value.toLowerCase(Locale.ROOT));
    }

    /** Locations de-duplicated through place aliases; "remote" is rejected because remote work is its own flag. */
    static List<String> cleanLocations(List<String> values) {
        var locations = clean(values, Recommender::placeKey);
        if (locations.stream().anyMatch(location -> location.equalsIgnoreCase("remote"))) throw badPreferences();
        return locations;
    }

    /** Validates, strips and de-duplicates by {@code key}, keeping the first spelling (e.g. Bangalore over Bengaluru). */
    private static List<String> clean(List<String> values, Function<String, String> key) {
        if (values == null || values.size() > 10) throw badPreferences();
        for (String value : values) {
            if (value == null || value.isBlank() || value.length() > 80 || value.indexOf('\0') >= 0) {
                throw badPreferences();
            }
        }
        var seen = new HashSet<String>();
        var result = new ArrayList<String>();
        for (String value : values) {
            var stripped = value.strip();
            if (seen.add(key.apply(stripped))) result.add(stripped);
        }
        return List.copyOf(result);
    }

    private static ResponseStatusException badPreferences() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid student preferences");
    }

    record Session(boolean authenticated, boolean loginAvailable, String name, String email) {}
    record Profile(String status, List<String> roles, List<String> locations, boolean remote, Integer graduationYear,
                   String employmentPreference) {
        Profile {
            // Older JSON documents have no employment field. Infer the intent without changing their role chips.
            if (employmentPreference == null) {
                employmentPreference = roles != null && roles.stream().anyMatch(Recommender::isGenericInternshipRole)
                        ? INTERNSHIPS : ANY_EMPLOYMENT;
            }
        }
    }

    record Preferences(List<String> roles, List<String> locations, boolean remote, Integer graduationYear,
                       String employmentPreference) {}
}
