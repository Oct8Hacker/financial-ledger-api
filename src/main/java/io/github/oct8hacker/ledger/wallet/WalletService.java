package io.github.oct8hacker.ledger.wallet;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creates users and wallets (FR-1.1 to FR-1.5). Neither moves money, so neither needs a lock or a key. */
@Service
class WalletService {

    /** Outcome of a wallet creation that the controller turns into 201, 404 or 422. */
    sealed interface Created {
        record Wallet(WalletRepository.WalletRow wallet) implements Created {
        }

        record UserNotFound() implements Created {
        }

        record AlreadyExists() implements Created {
        }
    }

    private final WalletRepository repository;
    private final Clock clock;

    WalletService(WalletRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional
    public WalletResponses.User createUser() {
        UUID id = UUID.randomUUID();
        Instant createdAt = now();
        repository.insertUser(id, createdAt);
        return new WalletResponses.User(id, WalletResponses.timestamp(createdAt));
    }

    /**
     * The checks give clear answers in the common case; the schema's foreign key and
     * {@code UNIQUE (user_id, currency)} still decide a race, which the controller maps to the same answers.
     */
    @Transactional
    public Created createWallet(UUID userId, String currency) {
        if (!repository.userExists(userId)) {
            return new Created.UserNotFound();
        }
        if (repository.walletExists(userId, currency)) {
            return new Created.AlreadyExists();
        }
        UUID id = UUID.randomUUID();
        repository.insertWallet(id, userId, currency, now());
        return new Created.Wallet(repository.findWallet(id).orElseThrow());
    }

    private Instant now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
