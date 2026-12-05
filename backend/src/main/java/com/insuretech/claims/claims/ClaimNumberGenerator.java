package com.insuretech.claims.claims;

import jakarta.annotation.PostConstruct;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** New claim numbers come from a database sequence starting at 1004 (1001-1003 are seed claims). */
@Component
public class ClaimNumberGenerator {

    private final JdbcTemplate jdbc;

    public ClaimNumberGenerator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostConstruct
    void createSequence() {
        // H2 syntax; PostgreSQL would use `nextval('claim_number_seq')` instead.
        jdbc.execute("create sequence if not exists claim_number_seq start with 1004");
    }

    public String next() {
        Long n = jdbc.queryForObject("select next value for claim_number_seq", Long.class);
        return "CLM-" + n;
    }
}
