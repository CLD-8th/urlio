
package com.example.urlio.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JwtTokenProviderTest {

    private JwtTokenProvider jwtTokenProvider;

    @BeforeEach
    void setUp() {
        jwtTokenProvider = new JwtTokenProvider(
                "abcdefghijklmnopqrstuvwxyz123456",
                3600000,
                1209600000
        );
    }

    @Test
    void accessToken을_생성하고_검증한다() {

        String token = jwtTokenProvider.createAccessToken(
                1L,
                "testuser"
        );

        assertNotNull(token);
        assertTrue(jwtTokenProvider.validateToken(token));
        assertTrue(jwtTokenProvider.validateAccessToken(token));
        assertFalse(jwtTokenProvider.validateRefreshToken(token));

        assertEquals(1L, jwtTokenProvider.getUserId(token));
    }

    @Test
    void refreshToken을_생성하고_검증한다() {

        String token = jwtTokenProvider.createRefreshToken(
                1L,
                "testuser"
        );

        assertNotNull(token);
        assertTrue(jwtTokenProvider.validateToken(token));
        assertTrue(jwtTokenProvider.validateRefreshToken(token));
        assertFalse(jwtTokenProvider.validateAccessToken(token));

        assertEquals(1L, jwtTokenProvider.getUserId(token));
    }

    @Test
    void 만료된_토큰은_유효하지_않다() {

        JwtTokenProvider expiredProvider = new JwtTokenProvider(
                "abcdefghijklmnopqrstuvwxyz123456",
                -1000,
                -1000
        );

        String token = expiredProvider.createAccessToken(
                1L,
                "testuser"
        );

        assertFalse(expiredProvider.validateToken(token));
        assertFalse(expiredProvider.validateAccessToken(token));
    }

    @Test
    void 다른_비밀키로_서명된_토큰은_유효하지_않다() {

        String token = jwtTokenProvider.createAccessToken(
                1L,
                "testuser"
        );

        JwtTokenProvider anotherProvider = new JwtTokenProvider(
                "zyxwvutsrqponmlkjihgfedcba654321",
                3600000,
                1209600000
        );

        assertFalse(anotherProvider.validateToken(token));
        assertFalse(anotherProvider.validateAccessToken(token));
    }
}
