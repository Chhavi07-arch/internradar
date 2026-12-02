package dev.internradar.web;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Private portfolio data keyed by the verified student's account ID. */
@Component
class PortfolioStore {
    private final JdbcClient jdbc;
    private final JsonMapper json;

    PortfolioStore(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public Portfolio get(UUID owner) {
        return jdbc.sql("SELECT document::text FROM app.portfolios WHERE account_id = :owner")
                .param("owner", owner).query(String.class).optional()
                .map(document -> json.readValue(document, Portfolio.class)).orElse(Portfolio.EMPTY);
    }

    Portfolio put(UUID owner, Portfolio input) {
        var portfolio = Portfolio.checked(input);
        jdbc.sql("""
                INSERT INTO app.portfolios (account_id, document) VALUES (:owner, CAST(:document AS jsonb))
                ON CONFLICT (account_id) DO UPDATE SET document = excluded.document, updated_at = now()
                """).param("owner", owner).param("document", json.writeValueAsString(portfolio)).update();
        return portfolio;
    }
}
