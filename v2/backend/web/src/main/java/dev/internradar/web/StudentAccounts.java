package dev.internradar.web;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

/** Resolves the student account from the verified OIDC session, never from request data. */
@Component
class StudentAccounts {
    static final StudentController.Profile PENDING =
            new StudentController.Profile("pending", List.of(), List.of(), false, null, StudentController.ANY_EMPLOYMENT);
    private final JdbcClient jdbc;
    private final JsonMapper json = JsonMapper.builder().build();

    StudentAccounts(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    UUID account(OidcUser user) {
        if (user == null || user.getIssuer() == null || user.getSubject() == null || user.getSubject().isBlank()
                || !Boolean.TRUE.equals(user.getEmailVerified()) || user.getEmail() == null || user.getEmail().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return jdbc.sql("""
                INSERT INTO app.accounts (issuer, subject, email, display_name)
                VALUES (:issuer, :subject, :email, :name)
                ON CONFLICT (issuer, subject) DO UPDATE SET email = excluded.email, display_name = excluded.display_name
                RETURNING id
                """).param("issuer", user.getIssuer().toString()).param("subject", user.getSubject())
                .param("email", user.getEmail()).param("name", user.getFullName()).query(UUID.class).single();
    }

    StudentController.Profile profile(UUID id) {
        return jdbc.sql("SELECT document::text FROM app.profiles WHERE account_id = :id")
                .param("id", id).query(String.class).optional()
                .map(document -> json.readValue(document, StudentController.Profile.class)).orElse(PENDING);
    }
}
