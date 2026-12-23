package com.example.urlio.link;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "jwt.secret=abcdefghijklmnopqrstuvwxyz123456",
    "urlio.self-domains=urlio.example.com",
        "spring.datasource.url=jdbc:h2:mem:short-link-resilience;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration/common,classpath:db/migration/h2",
        "spring.jpa.hibernate.ddl-auto=validate"
})
class ShortLinkCollisionIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @MockitoSpyBean
    private ShortLinkRepository repository;

    @Autowired
    private ShortLinkWriter writer;

    @MockitoBean
    private ShortLinkCache cache;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void 비회원_링크_생성_중_고유_제약_충돌이_발생하면_새_트랜잭션으로_재시도해_복구한다() {
        Instant now = Instant.parse("2026-12-01T00:00:00Z");
        repository.saveAndFlush(new ShortLink("Race123", "https://example.com/existing", now, null));

        // Force TOCTOU race: pre-check reports available even though Race123 already exists in DB.
        doReturn(false).when(repository).existsByCodeAndStatus("Race123", LinkStatus.ACTIVE);

        Queue<String> codes = new ArrayDeque<>(List.of("Race123", "Safe456"));
        ShortLinkService service = new ShortLinkService(
                repository,
                cache,
                writer,
                Clock.fixed(now, ZoneOffset.UTC),
                List.of("urlio.example.com"),
                codes::remove
        );

        ShortLink created = service.createGuestLink("https://example.com/new-target");

        assertEquals("Safe456", created.getCode());
        assertEquals("https://example.com/new-target", created.getOriginalUrl());
        assertTrue(repository.findByCodeAndStatus("Safe456", LinkStatus.ACTIVE).isPresent());
        verify(cache).put(argThat(destination -> "Safe456".equals(destination.code())));
    }

    @Test
    void 자기_도메인_URL로_링크_생성을_요청하면_400을_반환한다() throws Exception {
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "url": "https://app.urlio.example.com:8443/Abc1234"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }
}
