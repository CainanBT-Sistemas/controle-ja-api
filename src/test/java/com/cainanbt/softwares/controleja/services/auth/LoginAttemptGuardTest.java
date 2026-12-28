package com.cainanbt.softwares.controleja.services.auth;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LoginAttemptGuardTest {

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
    private final LoginAttemptGuard guard = new LoginAttemptGuard(3, 6, Duration.ofMinutes(15),
            Duration.ofMinutes(15), Duration.ofMinutes(60), now::get);

    private void advance(int minutes) {
        now.set(now.get().plus(Duration.ofMinutes(minutes)));
    }

    private void fail(String email, String ip, int times) {
        for (int i = 0; i < times; i++) {
            guard.acquire(email, ip);
        }
    }

    @Test
    void blocksAfterTooManyFailuresAndReleasesLater() {
        fail("a@x.com", "1.1.1.1", 3);
        assertThrows(ResponseStatusException.class, () -> guard.acquire("a@x.com", "1.1.1.1"));
        assertDoesNotThrow(() -> guard.acquire("a@x.com", "2.2.2.2"));

        advance(16);
        assertDoesNotThrow(() -> guard.acquire("a@x.com", "1.1.1.1"));
    }

    @Test
    void blockDoublesWhenTheAttackContinues() {
        fail("a@x.com", "1.1.1.1", 3);
        advance(16);
        fail("a@x.com", "1.1.1.1", 3);
        advance(16);
        assertThrows(ResponseStatusException.class, () -> guard.acquire("a@x.com", "1.1.1.1"));
        advance(15);
        assertDoesNotThrow(() -> guard.acquire("a@x.com", "1.1.1.1"));
    }

    @Test
    void successClearsTheAccountAndDoesNotCountAgainstTheAddress() {
        for (int i = 0; i < 20; i++) {
            guard.acquire("a@x.com", "1.1.1.1");
            guard.succeeded("a@x.com", "1.1.1.1");
        }
        assertDoesNotThrow(() -> guard.acquire("a@x.com", "1.1.1.1"));
    }

    @Test
    void blockedAddressDoesNotCreateAccountKeys() {
        for (int i = 0; i < 6; i++) {
            guard.acquire("user" + i + "@x.com", "1.1.1.1");
        }
        int before = guard.size();
        for (int i = 0; i < 50; i++) {
            String email = "new" + i + "@x.com";
            assertThrows(ResponseStatusException.class, () -> guard.acquire(email, "1.1.1.1"));
        }
        assertEquals(before, guard.size());
    }

    @Test
    void fullMapKeepsActiveCountersAndRefusesNewKeys() {
        LoginAttemptGuard small = new LoginAttemptGuard(3, 6, Duration.ofMinutes(15), Duration.ofMinutes(15),
                Duration.ofMinutes(60), now::get, 8);
        small.acquire("victim@x.com", "1.1.1.1");
        small.acquire("victim@x.com", "1.1.1.1");
        for (int i = 0; i < 3; i++) {
            small.acquire("filler" + i + "@x.com", "2.2.2." + i);
        }
        assertEquals(8, small.size());

        assertThrows(ResponseStatusException.class, () -> small.acquire("other@x.com", "3.3.3.3"));
        assertEquals(8, small.size());
        small.acquire("victim@x.com", "1.1.1.1");
        assertThrows(ResponseStatusException.class, () -> small.acquire("victim@x.com", "1.1.1.1"));

        advance(61);
        assertDoesNotThrow(() -> small.acquire("other@x.com", "3.3.3.3"));
        assertEquals(2, small.size());
    }

    @Test
    void successfulLoginLeavesNothingBehind() {
        guard.acquire("a@x.com", "1.1.1.1");
        guard.succeeded("a@x.com", "1.1.1.1");
        assertEquals(0, guard.size());
    }

    @Test
    void blocksAnAddressThatTriesManyAccounts() {
        for (int i = 0; i < 6; i++) {
            guard.acquire("user" + i + "@x.com", "1.1.1.1");
        }
        assertThrows(ResponseStatusException.class, () -> guard.acquire("other@x.com", "1.1.1.1"));
    }
}
