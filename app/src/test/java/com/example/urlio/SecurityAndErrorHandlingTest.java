package com.example.urlio;

import com.example.urlio.exception.ForbiddenException;
import com.example.urlio.link.LinkStatsService;
import com.example.urlio.link.ShortLinkService;
import com.example.urlio.security.JwtTokenProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.MediaType;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.concurrent.CompletionException;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "URLIO_EXPIRE_LINKS_TOKEN=expire-links-test-token",
        "jwt.secret=abcdefghijklmnopqrstuvwxyz123456",
        "spring.datasource.url=jdbc:h2:mem:security-error-handling;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=none",
        "management.endpoint.health.probes.enabled=true",
        "management.health.redis.enabled=false"
})
class SecurityAndErrorHandlingTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private FilterChainProxy securityFilterChain;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private ShortLinkService shortLinkService;

    @MockitoBean
    private LinkStatsService linkStatsService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(securityFilterChain)
                .build();
    }

    @Test
    void 비로그인_상태로_홈과_Actuator_공개_경로에_접근할_수_있다() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk());
    }

    @Test
    void 미인증_사용자가_보호된_경로를_요청하면_401_JSON을_반환한다() throws Exception {
        mockMvc.perform(get("/api/users/me/links"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."))
                .andExpect(jsonPath("$.timestamp").doesNotExist());

        mockMvc.perform(delete("/api/links/Abc1234"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));

        mockMvc.perform(post("/api/users/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"dummy\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));

        mockMvc.perform(get("/api/protected/unknown"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));

        mockMvc.perform(get("/api/users/me/links")
                        .header("Authorization", "Bearer invalid-jwt-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));

        verifyNoInteractions(shortLinkService);
    }

    @Test
    void 만료_토큰_없이_내부_만료_경로를_호출하면_403_JSON을_반환한다()
            throws Exception {
        String accessToken = jwtTokenProvider.createAccessToken(1L, "tester");

        mockMvc.perform(post("/internal/expire-links")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("접근 권한이 없습니다."))
                .andExpect(jsonPath("$.timestamp").doesNotExist());

        mockMvc.perform(post("/internal/expire-links")
                        .header("Authorization", "Bearer " + accessToken)
                        .header("X-Expire-Links-Token", "wrong-token"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("접근 권한이 없습니다."));

        verifyNoInteractions(shortLinkService);
    }

    @Test
    void 유효한_만료_토큰으로_내부_만료_경로를_호출하면_200을_반환한다() throws Exception {
        when(shortLinkService.expireGuestLinks()).thenReturn(2);

        mockMvc.perform(post("/internal/expire-links")
                        .header("X-Expire-Links-Token", "expire-links-test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiredCount").value(2));
    }

    @Test
    void 접근_권한이_없는_요청은_403_JSON을_반환한다() throws Exception {
        String accessToken = jwtTokenProvider.createAccessToken(2L, "other-user");
        doThrow(new ForbiddenException("본인이 생성한 링크만 삭제할 수 있습니다."))
                .when(shortLinkService)
                .deleteMemberLink("Abc1234", 2L);

        mockMvc.perform(delete("/api/links/Abc1234")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("본인이 생성한 링크만 삭제할 수 있습니다."));
    }

    @Test
    void 잘못된_JSON_요청_본문이면_400_오류_응답을_반환한다() throws Exception {
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("요청 본문이 올바르지 않습니다."))
                .andExpect(jsonPath("$.timestamp").doesNotExist());

        mockMvc.perform(post("/api/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("요청 본문이 올바르지 않습니다."));
    }

    @Test
    void 존재하지_않는_리소스를_요청하면_404_오류_응답을_반환한다() throws Exception {
        mockMvc.perform(get("/nonexistent-resource"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("요청한 리소스를 찾을 수 없습니다."))
                .andExpect(jsonPath("$.timestamp").doesNotExist());

        String accessToken = jwtTokenProvider.createAccessToken(1L, "tester");

        mockMvc.perform(get("/api/nonexistent/route")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("요청한 리소스를 찾을 수 없습니다."))
                .andExpect(jsonPath("$.timestamp").doesNotExist());
    }

    @Test
    void 내부_상태_예외가_발생하면_500_오류_응답을_반환한다() throws Exception {
        when(shortLinkService.createGuestLink("https://example.com"))
                .thenThrow(new IllegalStateException(
                        "단축 코드를 만들지 못했습니다. 잠시 후 다시 시도해 주세요."));

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://example.com\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"))
                .andExpect(jsonPath("$.message").value("서버 내부 오류가 발생했습니다."))
                .andExpect(jsonPath("$.timestamp").doesNotExist());
    }

    @Test
    void 비동기_예외가_발생하면_일관된_오류_응답을_반환한다() throws Exception {
        String accessToken = jwtTokenProvider.createAccessToken(1L, "tester");

        when(linkStatsService.getMemberLinkStats(1L, 7))
                .thenThrow(new CompletionException(new RuntimeException("async failure")));

        mockMvc.perform(get("/api/users/me/links/stats")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"))
                .andExpect(jsonPath("$.message").value("서버 내부 오류가 발생했습니다."))
                .andExpect(jsonPath("$.timestamp").doesNotExist());

        when(linkStatsService.getMemberLinkStats(1L, 30))
                .thenThrow(new CompletionException(new QueryTimeoutException("storage timeout")));

        mockMvc.perform(get("/api/users/me/links/stats")
                        .param("days", "30")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value("요청을 처리할 저장소에 일시적인 문제가 발생했습니다."))
                .andExpect(jsonPath("$.timestamp").doesNotExist());
    }
}
