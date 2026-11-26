package io.github.oct8hacker.ledger;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** The application starts against PostgreSQL and Flyway applies its migrations. */
@SpringBootTest
@ActiveProfiles("test")
class FinancialLedgerApiApplicationTests {

    @Test
    void contextLoads() {
    }
}
