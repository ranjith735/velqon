package com.velqon.security;

import com.velqon.config.VelqonProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {

    @Test
    void generateAndValidateToken_roundTripsUsernameAndRejectsTampering() {
        VelqonProperties props = new VelqonProperties();
        props.getSecurity().setJwtSecret("test-secret-key-at-least-32-bytes-long!!");
        props.getSecurity().setJwtExpirationSeconds(3600);

        JwtService jwtService = new JwtService(props);
        jwtService.validateSecret();
        String token = jwtService.generateToken("user-1", "ranjith");

        assertTrue(jwtService.isValid(token));
        assertEquals("ranjith", jwtService.extractUsername(token));
        assertFalse(jwtService.isValid(token + "tampered"));
    }

    @Test
    void validateSecret_rejectsMissingShortOrPlaceholderSecrets() {
        for (String bad : new String[]{"", "short", "change-this-to-a-random-32-plus-byte-secret", "velqon-dev-secret-key-must-be-at-least-32-bytes-long"}) {
            VelqonProperties props = new VelqonProperties();
            props.getSecurity().setJwtSecret(bad);
            JwtService jwtService = new JwtService(props);
            assertThrows(IllegalStateException.class, jwtService::validateSecret);
        }
    }
}
