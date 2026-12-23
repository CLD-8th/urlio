package com.example.urlio.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RefreshTokenServiceTest {

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private RefreshTokenService refreshTokenService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        refreshTokenService = new RefreshTokenService(redisTemplate);
    }

    @Test
    void Refresh_Token을_사용자_키와_TTL로_저장한다() {
        Duration ttl = Duration.ofDays(14);

        refreshTokenService.save(42L, "refresh-token-value", ttl);

        verify(valueOps).set("refresh:42", "refresh-token-value", ttl);
    }

    @Test
    void 저장된_Refresh_Token과_입력값이_같을_때만_true를_반환한다() {
        when(valueOps.get("refresh:42")).thenReturn("refresh-token-value");

        assertTrue(refreshTokenService.matches(42L, "refresh-token-value"));
        assertFalse(refreshTokenService.matches(42L, "wrong-token"));
    }

    @Test
    void 저장된_Refresh_Token이_없으면_false를_반환한다() {
        when(valueOps.get("refresh:99")).thenReturn(null);

        assertFalse(refreshTokenService.matches(99L, "any-token"));
    }

    @Test
    void 삭제_시_사용자의_Refresh_Token_키를_제거한다() {
        refreshTokenService.delete(42L);

        verify(redisTemplate).delete("refresh:42");
    }
}
