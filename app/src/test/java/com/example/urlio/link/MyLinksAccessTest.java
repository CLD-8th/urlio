
package com.example.urlio.link;

import com.example.urlio.security.JwtTokenProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "jwt.secret=abcdefghijklmnopqrstuvwxyz123456",
        "spring.datasource.url=jdbc:h2:mem:my-links-access;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=none"
})
class MyLinksAccessTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private FilterChainProxy securityFilterChain;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private ShortLinkRepository repository;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(securityFilterChain)
                .build();
    }

    @Test
    void 토큰이_없는_요청은_401로_거부한다() throws Exception {

        mvc.perform(get("/api/users/me/links"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(repository);
    }

    @Test
    void 인증된_요청은_토큰의_사용자_ID에_해당하는_링크만_조회한다() throws Exception {

        Instant createdAt = Instant.now();

        ShortLink linkA = new ShortLink(
                "Abc1234",
                "https://example.com/a",
                createdAt,
                null,
                1L
        );

        ShortLink linkB = new ShortLink(
                "Def5678",
                "https://example.com/b",
                createdAt,
                null,
                2L
        );

        when(repository.findAllByUserIdAndStatusOrderByCreatedAtDesc(1L, LinkStatus.ACTIVE))
                .thenReturn(List.of(linkA));

        when(repository.findAllByUserIdAndStatusOrderByCreatedAtDesc(2L, LinkStatus.ACTIVE))
                .thenReturn(List.of(linkB));

        String token = jwtTokenProvider.createAccessToken(1L, "user-a");

        mvc.perform(get("/api/users/me/links")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].code").value("Abc1234"))
                .andExpect(jsonPath("$[0].originalUrl")
                        .value("https://example.com/a"));

        verify(repository).findAllByUserIdAndStatusOrderByCreatedAtDesc(1L, LinkStatus.ACTIVE);
        verifyNoMoreInteractions(repository);
    }
}
