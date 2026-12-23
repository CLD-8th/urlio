package com.example.urlio.link;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShortLinkCacheTest {

    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");
    private static final Duration DEFAULT_TTL = Duration.ofDays(7);

    private StringRedisTemplate redis;
    private ValueOperations<String, String> valueOps;
    private ShortLinkCache cache;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        cache = new ShortLinkCache(redis, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void 캐시_미스면_빈_Optional을_반환한다() {
        when(valueOps.get("short:Abc1234")).thenReturn(null);

        assertTrue(cache.get("Abc1234").isEmpty());
        verify(redis, never()).expire(anyString(), any(Duration.class));
    }

    @Test
    void 비회원_링크를_조회하면_디코딩하고_남은_TTL을_갱신한다() {
        Instant expiresAt = NOW.plus(Duration.ofHours(12));
        String encodedUrl = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("https://example.com/guest".getBytes(StandardCharsets.UTF_8));
        when(valueOps.get("short:Abc1234"))
                .thenReturn("10|" + expiresAt + "|" + encodedUrl);

        Optional<LinkDestination> result = cache.get("Abc1234");

        assertEquals(
                Optional.of(new LinkDestination(10L, "Abc1234", "https://example.com/guest", expiresAt)),
                result
        );
        verify(redis).expire("short:Abc1234", Duration.ofHours(12));
    }

    @Test
    void 만료가_없는_회원_링크를_조회하면_디코딩하고_기본_TTL을_갱신한다() {
        String encodedUrl = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("https://example.com/member".getBytes(StandardCharsets.UTF_8));
        when(valueOps.get("short:Mem1234"))
                .thenReturn("20|-|" + encodedUrl);

        Optional<LinkDestination> result = cache.get("Mem1234");

        assertEquals(
                Optional.of(new LinkDestination(20L, "Mem1234", "https://example.com/member", null)),
                result
        );
        verify(redis).expire("short:Mem1234", DEFAULT_TTL);
    }

    @Test
    void 캐시된_항목이_만료되었으면_삭제하고_빈_Optional을_반환한다() {
        Instant expiredAt = NOW.minusSeconds(1);
        String encodedUrl = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("https://example.com/expired".getBytes(StandardCharsets.UTF_8));
        when(valueOps.get("short:Exp1234"))
                .thenReturn("30|" + expiredAt + "|" + encodedUrl);

        assertTrue(cache.get("Exp1234").isEmpty());
        verify(redis).delete("short:Exp1234");
    }

    @Test
    void 캐시된_항목의_형식이_손상되었으면_삭제하고_빈_Optional을_반환한다() {
        when(valueOps.get("short:Bad1234")).thenReturn("not-a-valid-entry");

        assertTrue(cache.get("Bad1234").isEmpty());
        verify(redis).delete("short:Bad1234");
    }

    @Test
    void 조회_중_Redis_예외가_발생하면_빈_Optional을_반환한다() {
        when(valueOps.get("short:Err1234"))
                .thenThrow(new DataAccessResourceFailureException("Redis down"));

        assertTrue(cache.get("Err1234").isEmpty());
    }

    @Test
    void 회원_링크를_저장하면_기본_TTL로_캐시에_저장한다() {
        LinkDestination destination = new LinkDestination(1L, "Mem1234", "https://example.com", null);
        String expectedEncodedUrl = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("https://example.com".getBytes(StandardCharsets.UTF_8));

        cache.put(destination);

        verify(valueOps).set("short:Mem1234", "1|-|" + expectedEncodedUrl, DEFAULT_TTL);
    }

    @Test
    void 비회원_링크를_저장하면_남은_만료_시간에_맞춰_TTL을_설정한다() {
        Instant expiresAt = NOW.plus(Duration.ofDays(2));
        LinkDestination destination = new LinkDestination(2L, "Gst1234", "https://example.com/g", expiresAt);
        String expectedEncodedUrl = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("https://example.com/g".getBytes(StandardCharsets.UTF_8));

        cache.put(destination);

        verify(valueOps).set("short:Gst1234", "2|" + expiresAt + "|" + expectedEncodedUrl, Duration.ofDays(2));
    }

    @Test
    void 이미_만료된_링크는_캐시에_저장하지_않는다() {
        LinkDestination expired = new LinkDestination(3L, "Old1234", "https://example.com/old", NOW);

        cache.put(expired);

        verify(valueOps, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void 저장_중_Redis_예외가_발생해도_예외를_전파하지_않는다() {
        doThrow(new DataAccessResourceFailureException("Redis down"))
                .when(valueOps).set(anyString(), anyString(), any(Duration.class));

        cache.put(new LinkDestination(4L, "Err1234", "https://example.com", null));
    }

    @Test
    void 캐시_삭제_시_키를_제거하고_Redis_예외는_전파하지_않는다() {
        cache.evict("Abc1234");
        verify(redis).delete("short:Abc1234");

        doThrow(new DataAccessResourceFailureException("Redis down"))
                .when(redis).delete("short:Err1234");
        cache.evict("Err1234");
    }
}
