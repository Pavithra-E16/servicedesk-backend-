package com.sconex.ticketmanagement.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Exercises the application's own PasswordEncoder bean, not a hash copied from a database. */
class PasswordEncoderTest {

    private final PasswordEncoder passwordEncoder = new SecurityConfig().passwordEncoder();

    @Test
    void hashesVerifyAndAreSalted() {
        String raw = "Developer@123";
        String hash = passwordEncoder.encode(raw);

        assertTrue(passwordEncoder.matches(raw, hash));
        assertFalse(passwordEncoder.matches("developer@123", hash));
        assertFalse(passwordEncoder.matches("", hash));
        // Random salt: the same password never produces the same hash twice.
        assertNotEquals(hash, passwordEncoder.encode(raw));
    }

    @Test
    void usesBcryptWithCost12() {
        assertTrue(passwordEncoder.encode("Passw0rd!").startsWith("$2a$12$"));
    }
}
