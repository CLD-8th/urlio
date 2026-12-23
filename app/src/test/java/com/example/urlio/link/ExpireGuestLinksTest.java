package com.example.urlio.link;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "URLIO_EXPIRE_LINKS_TOKEN=expire-links-test-token",
        "jwt.secret=abcdefghijklmnopqrstuvwxyz123456",
        "spring.datasource.url=jdbc:h2:mem:expire-guest-links;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class ExpireGuestLinksTest {

    @Autowired
    private ShortLinkRepository repository;

    @Autowired
    private ShortLinkService service;

    @MockitoBean
    private ShortLinkCache cache;

    @Test
    void 만료_시각이_지난_비회원_링크만_만료시키고_재시도_시_0을_반환한다() {
        Instant now = Instant.now();
        Instant createdAt = now.minus(8, ChronoUnit.DAYS);
        String url = "https://example.com/expiry-test";

        repository.save(new ShortLink("Expired", url, createdAt, now.minusSeconds(60)));
        repository.save(new ShortLink("Current", url, createdAt, now.plus(1, ChronoUnit.DAYS)));
        repository.save(new ShortLink("NoLimit", url, createdAt, null));

        assertEquals(1, service.expireGuestLinks());
        assertEquals(LinkStatus.EXPIRED, repository.findByCode("Expired").orElseThrow().getStatus());
        assertEquals(LinkStatus.ACTIVE, repository.findByCode("Current").orElseThrow().getStatus());
        assertEquals(LinkStatus.ACTIVE, repository.findByCode("NoLimit").orElseThrow().getStatus());

        assertEquals(0, service.expireGuestLinks());
        verify(cache).evict("Expired");
        verifyNoMoreInteractions(cache);
    }
        @Autowired
    private WebApplicationContext webContext;

    @Autowired
    private FilterChainProxy securityFilterChain;

    @Test
    void 설정된_토큰이_있을_때만_내부_만료_API를_실행한다() throws Exception {
        Instant now = Instant.now();
        String code = "AuthExp";
        repository.save(new ShortLink(code, "https://example.com/expiry-auth-test",
                now.minus(8, ChronoUnit.DAYS), now.minusSeconds(60)));

        var mvc = MockMvcBuilders.webAppContextSetup(webContext)
                .addFilters(securityFilterChain)
                .build();
        String path = "/internal/expire-links";

        mvc.perform(post(path))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(path).header("X-Expire-Links-Token", "wrong-token"))
                .andExpect(status().isUnauthorized());
        assertEquals(LinkStatus.ACTIVE, repository.findByCode(code).orElseThrow().getStatus());

        mvc.perform(post(path).header("X-Expire-Links-Token", "expire-links-test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiredCount").value(1));
        assertEquals(LinkStatus.EXPIRED, repository.findByCode(code).orElseThrow().getStatus());
    }
}
