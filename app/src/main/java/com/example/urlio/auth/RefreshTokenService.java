
package com.example.urlio.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    private static final String KEY_PREFIX = "refresh:";

    private final StringRedisTemplate redisTemplate;
    private final Clock clock;
    // StringRedisTemplate 빈이 없는 환경(예: Redis 없는 local 프로파일)에서만 사용하는 인메모리 폴백 저장소입니다.
    private final Map<Long, InMemoryToken> inMemoryTokens = new ConcurrentHashMap<>();

    @Autowired
    public RefreshTokenService(ObjectProvider<StringRedisTemplate> redisTemplateProvider) {
        this(redisTemplateProvider.getIfAvailable(), Clock.systemUTC());
    }

    public RefreshTokenService(StringRedisTemplate redisTemplate) {
        this(redisTemplate, Clock.systemUTC());
    }

    RefreshTokenService(StringRedisTemplate redisTemplate, Clock clock) {
        this.redisTemplate = redisTemplate;
        this.clock = clock;
    }

    public void save(Long userId, String refreshToken, Duration ttl) {
        if (redisTemplate == null) {
            if (userId == null) {
                return;
            }
            if (ttl == null || ttl.isZero() || ttl.isNegative()) {
                inMemoryTokens.remove(userId);
                return;
            }
            inMemoryTokens.put(userId, new InMemoryToken(refreshToken, clock.instant().plus(ttl)));
            return;
        }

        String key = KEY_PREFIX + userId;

        try {
            redisTemplate.opsForValue().set(key, refreshToken, ttl);
        } catch (DataAccessException exception) {
            log.warn("Redis write failed for refresh token of user {}; continuing in degraded mode",
                    userId, exception);
        }
    }

    public boolean matches(Long userId, String refreshToken) {
        if (redisTemplate == null) {
            if (userId == null) {
                return false;
            }
            InMemoryToken stored = inMemoryTokens.get(userId);
            if (stored == null) {
                return false;
            }
            if (!stored.expiresAt().isAfter(clock.instant())) {
                inMemoryTokens.remove(userId, stored);
                return false;
            }
            return Objects.equals(stored.token(), refreshToken);
        }

        String key = KEY_PREFIX + userId;

        final String savedToken;
        try {
            savedToken = redisTemplate.opsForValue().get(key);
        } catch (DataAccessException exception) {
            log.warn("Redis read failed for refresh token of user {}; treating token as unmatched",
                    userId, exception);
            return false;
        }

        return savedToken != null && Objects.equals(savedToken, refreshToken);
    }

    public void delete(Long userId) {
        if (redisTemplate == null) {
            if (userId != null) {
                inMemoryTokens.remove(userId);
            }
            return;
        }

        String key = KEY_PREFIX + userId;

        try {
            redisTemplate.delete(key);
        } catch (DataAccessException exception) {
            log.warn("Redis delete failed for refresh token of user {}", userId, exception);
        }
    }

    private record InMemoryToken(String token, Instant expiresAt) {
    }
}
