package io.github.oct8hacker.ledger;

import java.time.ZoneOffset;
import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Entry point of the Financial Ledger and Digital Wallet API. */
@SpringBootApplication
@EnableScheduling
public class FinancialLedgerApiApplication {

    static {
        // The ledger works in UTC everywhere. This also stops the PostgreSQL driver from sending
        // the machine's own zone name: Windows machines in India report "Asia/Calcutta", which
        // PostgreSQL 18 rejects at connection time. Static, so tests get it too.
        TimeZone.setDefault(TimeZone.getTimeZone(ZoneOffset.UTC));
    }

    public static void main(String[] args) {
        SpringApplication.run(FinancialLedgerApiApplication.class, args);
    }
}
