package com.example.urlio;

import com.example.urlio.link.LinkDestination;
import com.example.urlio.link.ShortLinkCache;
import com.example.urlio.auth.RefreshTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "jwt.secret=abcdefghijklmnopqrstuvwxyz123456"
)
@ActiveProfiles("local")
class LocalProfileStartupTest {

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectProvider<StringRedisTemplate> redisTemplateProvider;

    @Autowired
    private ShortLinkCache shortLinkCache;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Test
    void local_프로파일은_Redis_없이_기동되고_헬스체크가_UP을_반환한다() throws Exception {
        assertNull(redisTemplateProvider.getIfAvailable());

        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/actuator/health"))
                .GET()
                .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"UP\""), "Unexpected health body: " + response.body());
    }

    @Test
    void local_프로파일은_Redis_없이_캐시와_리프레시_토큰_폴백이_동작한다() {
        LinkDestination destination = new LinkDestination(
                1L,
                "Abc1234",
                "https://example.com",
                Instant.now().plusSeconds(60)
        );
        shortLinkCache.put(destination);
        assertTrue(shortLinkCache.get("Abc1234").isEmpty());
        shortLinkCache.evict("Abc1234");

        refreshTokenService.save(101L, "local-refresh-token", Duration.ofMinutes(5));
        assertTrue(refreshTokenService.matches(101L, "local-refresh-token"));
        assertFalse(refreshTokenService.matches(101L, "other-token"));

        refreshTokenService.delete(101L);
        assertFalse(refreshTokenService.matches(101L, "local-refresh-token"));

        refreshTokenService.save(101L, "expired-token", Duration.ZERO);
        assertFalse(refreshTokenService.matches(101L, "expired-token"));
    }
}
