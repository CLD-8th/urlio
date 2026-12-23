package com.example.urlio.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RefreshTokenServiceResilienceTest {

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private RefreshTokenService service;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        service = new RefreshTokenService(redisTemplate);
    }

    @Test
    void Redis_장애_시_Refresh_Token_저장은_예외를_무시하고_정상_종료된다() {
        doThrow(new DataAccessResourceFailureException("Redis unavailable"))
                .when(valueOperations)
                .set("refresh:1", "token-1", Duration.ofDays(14));

        assertDoesNotThrow(() -> service.save(1L, "token-1", Duration.ofDays(14)));
        verify(valueOperations).set("refresh:1", "token-1", Duration.ofDays(14));
    }

    @Test
    void Redis_장애_시_Refresh_Token_일치_여부는_false를_반환한다() {
        when(valueOperations.get("refresh:1"))
                .thenThrow(new DataAccessResourceFailureException("Redis unavailable"));

        assertFalse(service.matches(1L, "token-1"));
    }

    @Test
    void 저장된_Refresh_Token과_일치할_때만_true를_반환한다() {
        when(valueOperations.get("refresh:1")).thenReturn("token-1");
        when(valueOperations.get("refresh:2")).thenReturn(null);

        assertTrue(service.matches(1L, "token-1"));
        assertFalse(service.matches(1L, "other-token"));
        assertFalse(service.matches(2L, null));
    }

    @Test
    void Redis_장애_시_Refresh_Token_삭제는_예외를_무시한다() {
        when(redisTemplate.delete("refresh:1"))
                .thenThrow(new DataAccessResourceFailureException("Redis unavailable"));

        assertDoesNotThrow(() -> service.delete(1L));
        verify(redisTemplate).delete("refresh:1");
    }
}
