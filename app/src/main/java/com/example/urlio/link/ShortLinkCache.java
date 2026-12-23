package com.example.urlio.link;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

/** 활성 단축 링크 리다이렉트 대상을 저장하는 Redis 캐시입니다. */
@Component
public class ShortLinkCache {

    private static final Logger log = LoggerFactory.getLogger(ShortLinkCache.class);
    private static final String KEY_PREFIX = "short:";
    private static final Duration DEFAULT_TTL = Duration.ofDays(7);

    private final StringRedisTemplate redis;
    private final Clock clock;

    @Autowired
    public ShortLinkCache(ObjectProvider<StringRedisTemplate> redisProvider) {
        this(redisProvider.getIfAvailable(), Clock.systemUTC());
    }

    public ShortLinkCache(StringRedisTemplate redis) {
        this(redis, Clock.systemUTC());
    }

    ShortLinkCache(StringRedisTemplate redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    public Optional<LinkDestination> get(String code) {
        if (redis == null) {
            return Optional.empty();
        }

        String key = key(code);
        final String value;
        try {
            value = redis.opsForValue().get(key);
        } catch (DataAccessException exception) {
            log.warn("Redis read failed for short link {}; falling back to the database", code);
            return Optional.empty();
        }

        if (value == null) {
            return Optional.empty();
        }

        final LinkDestination destination;
        try {
            destination = decode(code, value);
        } catch (RuntimeException exception) {
            log.warn("Invalid Redis cache entry for short link {}; evicting it", code);
            evict(code);
            return Optional.empty();
        }

        Instant now = clock.instant();
        if (isExpired(destination, now)) {
            evict(code);
            return Optional.empty();
        }

        refreshTtl(key, destination, now);
        return Optional.of(destination);
    }

    public void put(LinkDestination destination) {
        if (redis == null) {
            return;
        }

        Instant now = clock.instant();
        Duration ttl = ttlFor(destination, now);
        if (ttl.isZero() || ttl.isNegative()) {
            return;
        }

        try {
            // 만료 시간과 함께 SET을 원자적으로 수행해 TTL 없는 캐시 항목이 남지 않도록 합니다.
            redis.opsForValue().set(key(destination.code()), encode(destination), ttl);
        } catch (DataAccessException exception) {
            log.warn("Redis write failed for short link {}; the database remains authoritative", destination.code());
        }
    }

    public void evict(String code) {
        if (redis == null) {
            return;
        }

        try {
            redis.delete(key(code));
        } catch (DataAccessException exception) {
            log.warn("Redis eviction failed for short link {}", code);
        }
    }

    private void refreshTtl(String key, LinkDestination destination, Instant now) {
        Duration ttl = ttlFor(destination, now);
        if (ttl.isZero() || ttl.isNegative()) {
            evict(destination.code());
            return;
        }
        try {
            redis.expire(key, ttl);
        } catch (DataAccessException exception) {
            // TTL 갱신 실패가 정상적인 리다이렉트 응답을 막지 않도록 무시합니다.
            log.warn("Redis TTL refresh failed for short link {}", destination.code());
        }
    }

    private Duration ttlFor(LinkDestination destination, Instant now) {
        if (destination.expiresAt() == null) {
            return DEFAULT_TTL;
        }
        Duration remaining = Duration.between(now, destination.expiresAt());
        if (remaining.isZero() || remaining.isNegative()) {
            return Duration.ZERO;
        }
        return remaining.compareTo(DEFAULT_TTL) < 0 ? remaining : DEFAULT_TTL;
    }

    private boolean isExpired(LinkDestination destination, Instant now) {
        return destination.expiresAt() != null && !destination.expiresAt().isAfter(now);
    }

    private String key(String code) {
        return KEY_PREFIX + code;
    }

    private String encode(LinkDestination destination) {
        String expiry = destination.expiresAt() == null ? "-" : destination.expiresAt().toString();
        String encodedUrl = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(destination.originalUrl().getBytes(StandardCharsets.UTF_8));
        return destination.id() + "|" + expiry + "|" + encodedUrl;
    }

    private LinkDestination decode(String code, String value) {
        String[] parts = value.split("\\|", 3);
        if (parts.length != 3) {
            throw new IllegalArgumentException("Unexpected cache value format");
        }
        Long id = Long.parseLong(parts[0]);
        Instant expiresAt = "-".equals(parts[1]) ? null : Instant.parse(parts[1]);
        String originalUrl = new String(Base64.getUrlDecoder().decode(parts[2]), StandardCharsets.UTF_8);
        return new LinkDestination(id, code, originalUrl, expiresAt);
    }
}
