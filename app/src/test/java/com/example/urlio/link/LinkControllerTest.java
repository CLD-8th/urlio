
package com.example.urlio.link;

import com.example.urlio.exception.ForbiddenException;
import com.example.urlio.exception.NotFoundException;
import com.example.urlio.security.JwtAuthenticationFilter;
import com.example.urlio.security.JwtTokenProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@WebMvcTest(LinkController.class)
@Import(LinkControllerTest.JwtFilterTestConfig.class)
class LinkControllerTest {

    private static final String CODE = "Abc1234";
    private static final String ORIGINAL_URL = "https://example.com/article";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ShortLinkService shortLinkService;

    @MockitoBean
    private DynamoDbClickStatsRecorder clickStatsRecorder;

    @MockitoBean
    private LinkStatsService linkStatsService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @TestConfiguration
    @EnableWebSecurity
    static class JwtFilterTestConfig {

        @Bean
        JwtAuthenticationFilter jwtAuthenticationFilter(
                JwtTokenProvider jwtTokenProvider
        ) {
            return new JwtAuthenticationFilter(jwtTokenProvider);
        }

        @Bean
        FilterRegistrationBean<JwtAuthenticationFilter> jwtFilterRegistration(
                JwtAuthenticationFilter filter
        ) {
            FilterRegistrationBean<JwtAuthenticationFilter> registration =
                    new FilterRegistrationBean<>(filter);

            registration.setEnabled(false);

            return registration;
        }

        @Bean
        SecurityFilterChain testSecurityFilterChain(
                HttpSecurity http,
                JwtAuthenticationFilter jwtAuthenticationFilter
        ) throws Exception {

            http
                    .addFilterBefore(
                            jwtAuthenticationFilter,
                            UsernamePasswordAuthenticationFilter.class
                    )
                    .csrf(csrf -> csrf.disable())
                    .formLogin(form -> form.disable())
                    .httpBasic(basic -> basic.disable())
                    .sessionManagement(session ->
                            session.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                    )
                    .authorizeHttpRequests(auth ->
                            auth.anyRequest().permitAll()
                    );

            return http.build();
        }
    }

    // FR-1/FR-2: 단축 링크 생성

    @Test
    void 비회원도_단축_링크를_생성할_수_있다() throws Exception {
        Instant createdAt = Instant.parse("2026-12-01T00:00:00Z");
        Instant expiresAt = Instant.parse("2026-12-08T00:00:00Z");
        ShortLink guestLink = new ShortLink(CODE, ORIGINAL_URL, createdAt, expiresAt);

        when(shortLinkService.createGuestLink(ORIGINAL_URL))
                .thenReturn(guestLink);

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"" + ORIGINAL_URL + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(CODE))
                .andExpect(jsonPath("$.shortUrl").value("http://localhost/" + CODE))
                .andExpect(jsonPath("$.originalUrl").value(ORIGINAL_URL))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-08T00:00:00Z"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        verify(shortLinkService).createGuestLink(ORIGINAL_URL);
        verify(shortLinkService, never()).createMemberLink(anyString(), anyLong());
    }

    @Test
    void 로그인한_사용자는_만료_없는_회원_링크를_생성한다() throws Exception {
        when(jwtTokenProvider.validateAccessToken("valid-token"))
                .thenReturn(true);
        when(jwtTokenProvider.getUserId("valid-token"))
                .thenReturn(1L);

        Instant createdAt = Instant.parse("2026-12-01T00:00:00Z");
        ShortLink memberLink = new ShortLink(CODE, ORIGINAL_URL, createdAt, null, 1L);

        when(shortLinkService.createMemberLink(ORIGINAL_URL, 1L))
                .thenReturn(memberLink);

        mockMvc.perform(post("/api/links")
                        .header("Authorization", "Bearer valid-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"" + ORIGINAL_URL + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(CODE))
                .andExpect(jsonPath("$.shortUrl").value("http://localhost/" + CODE))
                .andExpect(jsonPath("$.originalUrl").value(ORIGINAL_URL))
                .andExpect(jsonPath("$.expiresAt").isEmpty())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        verify(shortLinkService).createMemberLink(ORIGINAL_URL, 1L);
        verify(shortLinkService, never()).createGuestLink(anyString());
    }

    @Test
    void 잘못된_URL로_링크를_생성하면_400을_반환한다() throws Exception {
        when(shortLinkService.createGuestLink("ftp://example.com"))
                .thenThrow(new IllegalArgumentException("http 또는 https URL만 단축할 수 있습니다."));

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"ftp://example.com\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("http 또는 https URL만 단축할 수 있습니다."));
    }

    // FR-4: 내 링크 목록 조회

    @Test
    void 로그인한_사용자의_ACTIVE_링크만_조회한다() throws Exception {

        when(jwtTokenProvider.validateAccessToken("valid-token"))
                .thenReturn(true);

        when(jwtTokenProvider.getUserId("valid-token"))
                .thenReturn(1L);

        ShortLink link = new ShortLink(
                "abc1234",
                "https://example.com",
                Instant.parse("2026-12-01T00:00:00Z"),
                null,
                1L
        );

        when(shortLinkService.findMemberLinks(1L))
                .thenReturn(List.of(link));

        mockMvc.perform(get("/api/users/me/links")
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$[0].code").value("abc1234"))
                .andExpect(jsonPath("$[0].originalUrl").value("https://example.com"))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"));

        verify(shortLinkService).findMemberLinks(1L);
    }

    @Test
    void 링크가_없으면_빈_배열을_반환한다() throws Exception {

        when(jwtTokenProvider.validateAccessToken("valid-token"))
                .thenReturn(true);

        when(jwtTokenProvider.getUserId("valid-token"))
                .thenReturn(1L);

        when(shortLinkService.findMemberLinks(1L))
                .thenReturn(List.of());

        mockMvc.perform(get("/api/users/me/links")
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        verify(shortLinkService).findMemberLinks(1L);
    }

    @Test
    void 인증되지_않은_사용자는_조회할_수_없다() throws Exception {

        mockMvc.perform(get("/api/users/me/links"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));

        verify(shortLinkService, never()).findMemberLinks(anyLong());
    }

    // FR-3: 회원 링크별 클릭 통계 조회

    @Test
    void 통계_조회_기간을_생략하면_최근_7일을_조회한다() throws Exception {

        when(jwtTokenProvider.validateAccessToken("valid-token"))
                .thenReturn(true);

        when(jwtTokenProvider.getUserId("valid-token"))
                .thenReturn(1L);

        when(linkStatsService.getMemberLinkStats(1L, 7))
                .thenReturn(List.of(
                        new LinkStatsService.LinkStats(
                                "abc1234",
                                "https://example.com",
                                5L,
                                List.of(
                                        new LinkStatsService.DailyClicks("2026-11-30", 2L),
                                        new LinkStatsService.DailyClicks("2026-12-01", 3L)
                                )
                        )
                ));

        mockMvc.perform(get("/api/users/me/links/stats")
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.days").value(7))
                .andExpect(jsonPath("$.links[0].code").value("abc1234"))
                .andExpect(jsonPath("$.links[0].originalUrl").value("https://example.com"))
                .andExpect(jsonPath("$.links[0].totalClicks").value(5))
                .andExpect(jsonPath("$.links[0].dailyClicks[0].date").value("2026-11-30"))
                .andExpect(jsonPath("$.links[0].dailyClicks[0].clicks").value(2))
                .andExpect(jsonPath("$.links[0].dailyClicks[1].date").value("2026-12-01"))
                .andExpect(jsonPath("$.links[0].dailyClicks[1].clicks").value(3));

        verify(linkStatsService).getMemberLinkStats(1L, 7);
    }

    @Test
    void 지정한_기간으로_통계를_조회한다() throws Exception {

        when(jwtTokenProvider.validateAccessToken("valid-token"))
                .thenReturn(true);

        when(jwtTokenProvider.getUserId("valid-token"))
                .thenReturn(1L);

        when(linkStatsService.getMemberLinkStats(1L, 30))
                .thenReturn(List.of());

        mockMvc.perform(get("/api/users/me/links/stats")
                        .param("days", "30")
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days").value(30))
                .andExpect(jsonPath("$.links").isArray())
                .andExpect(jsonPath("$.links").isEmpty());

        verify(linkStatsService).getMemberLinkStats(1L, 30);
    }


    @Test
    void 조회_기간이_0이면_400을_반환한다() throws Exception {

        when(jwtTokenProvider.validateAccessToken("valid-token"))
                .thenReturn(true);

        when(jwtTokenProvider.getUserId("valid-token"))
                .thenReturn(1L);

        mockMvc.perform(get("/api/users/me/links/stats")
                        .param("days", "0")
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message")
                        .value("조회 기간은 1일부터 90일까지 입력할 수 있습니다."));

        verifyNoInteractions(linkStatsService);
    }

    @Test
    void 조회_기간이_366이면_400을_반환한다() throws Exception {

        when(jwtTokenProvider.validateAccessToken("valid-token"))
                .thenReturn(true);

        when(jwtTokenProvider.getUserId("valid-token"))
                .thenReturn(1L);

        mockMvc.perform(get("/api/users/me/links/stats")
                        .param("days", "366")
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message")
                        .value("조회 기간은 1일부터 90일까지 입력할 수 있습니다."));

        verifyNoInteractions(linkStatsService);
    }

    @Test
    void 조회_기간에_숫자가_아닌_값을_입력하면_400을_반환한다() throws Exception {

        when(jwtTokenProvider.validateAccessToken("valid-token"))
                .thenReturn(true);

        mockMvc.perform(get("/api/users/me/links/stats")
                        .param("days", "abc")
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("잘못된 요청 파라미터입니다."));
    }

    @Test
    void 통계를_조회할_링크가_없으면_빈_목록을_반환한다() throws Exception {

        when(jwtTokenProvider.validateAccessToken("valid-token"))
                .thenReturn(true);

        when(jwtTokenProvider.getUserId("valid-token"))
                .thenReturn(1L);

        when(linkStatsService.getMemberLinkStats(1L, 7))
                .thenReturn(List.of());

        mockMvc.perform(get("/api/users/me/links/stats")
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days").value(7))
                .andExpect(jsonPath("$.links").isEmpty());

        verify(linkStatsService).getMemberLinkStats(1L, 7);
    }


    @Test
    void 인증되지_않은_사용자는_통계를_조회할_수_없다() throws Exception {

        mockMvc.perform(get("/api/users/me/links/stats"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));

        verifyNoInteractions(linkStatsService);
    }


    // 기존 기능: 단축 링크 리다이렉트 및 클릭 기록

    @Test
    void 활성_링크는_클릭을_기록하지_않고_중간_확인_페이지로_리다이렉트한다()
            throws Exception {
        when(shortLinkService.findActiveLink(CODE))
                .thenReturn(Optional.of(
                        new LinkDestination(42L, CODE, ORIGINAL_URL, null)
                ));

        mockMvc.perform(get("/" + CODE))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/confirm-link?code=" + CODE));

        verifyNoInteractions(clickStatsRecorder);
    }

    @Test
    void 사용할_수_없는_링크는_클릭을_기록하지_않고_not_found로_리다이렉트한다() throws Exception {

        when(shortLinkService.findActiveLink(CODE))
                .thenReturn(Optional.empty());

        mockMvc.perform(get("/" + CODE))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/not-found"));

        verifyNoInteractions(clickStatsRecorder);
    }

    // FR-5: 회원 링크 삭제

    @Test
    void 로그인한_사용자는_본인의_링크를_삭제할_수_있다() throws Exception {

        when(jwtTokenProvider.validateAccessToken("valid-token"))
                .thenReturn(true);

        when(jwtTokenProvider.getUserId("valid-token"))
                .thenReturn(1L);

        mockMvc.perform(delete("/api/links/" + CODE)
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        verify(shortLinkService).deleteMemberLink(CODE, 1L);
    }

    @Test
    void 인증되지_않은_사용자는_링크를_삭제할_수_없다() throws Exception {

        mockMvc.perform(delete("/api/links/" + CODE))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));

        verify(shortLinkService, never())
                .deleteMemberLink(anyString(), anyLong());
    }


    @Test
    void 다른_사용자의_링크를_삭제하면_403을_반환한다() throws Exception {

        when(jwtTokenProvider.validateAccessToken("valid-token"))
                .thenReturn(true);

        when(jwtTokenProvider.getUserId("valid-token"))
                .thenReturn(2L);

        doThrow(new ForbiddenException("본인이 생성한 링크만 삭제할 수 있습니다."))
                .when(shortLinkService)
                .deleteMemberLink(CODE, 2L);

        mockMvc.perform(delete("/api/links/" + CODE)
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message")
                        .value("본인이 생성한 링크만 삭제할 수 있습니다."));

        verify(shortLinkService).deleteMemberLink(CODE, 2L);
    }

    @Test
    void 존재하지_않는_링크를_삭제하면_404를_반환한다() throws Exception {

        when(jwtTokenProvider.validateAccessToken("valid-token"))
                .thenReturn(true);

        when(jwtTokenProvider.getUserId("valid-token"))
                .thenReturn(1L);

        doThrow(new NotFoundException("링크를 찾을 수 없습니다."))
                .when(shortLinkService)
                .deleteMemberLink(CODE, 1L);

        mockMvc.perform(delete("/api/links/" + CODE)
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("링크를 찾을 수 없습니다."));

        verify(shortLinkService).deleteMemberLink(CODE, 1L);
    }

    @Test
    void destination_API는_클릭을_기록하지_않고_원본_URL을_반환한다()
            throws Exception {
        when(shortLinkService.findActiveLink(CODE))
                .thenReturn(Optional.of(
                        new LinkDestination(42L, CODE, ORIGINAL_URL, null)
                ));

        mockMvc.perform(get("/api/links/" + CODE + "/destination"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value(ORIGINAL_URL));

        verifyNoInteractions(clickStatsRecorder);
    }

    @Test
    void 링크가_없으면_destination_API는_404_JSON을_반환한다()
            throws Exception {
        when(shortLinkService.findActiveLink(CODE))
                .thenReturn(Optional.empty());

        mockMvc.perform(get("/api/links/" + CODE + "/destination"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("링크를 찾을 수 없습니다."));

        verifyNoInteractions(clickStatsRecorder);
    }

    @Test
    void 링크가_없으면_클릭_확인_API는_404_JSON을_반환한다()
            throws Exception {
        when(shortLinkService.findActiveLink(CODE))
                .thenReturn(Optional.empty());

        mockMvc.perform(post("/api/links/" + CODE + "/click"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("링크를 찾을 수 없습니다."));

        verifyNoInteractions(clickStatsRecorder);
    }

    @Test
    void 클릭_확인_API는_클릭을_1회_기록하고_원본_URL을_반환한다()
            throws Exception {
        when(shortLinkService.findActiveLink(CODE))
                .thenReturn(Optional.of(
                        new LinkDestination(42L, CODE, ORIGINAL_URL, null)
                ));

        mockMvc.perform(post("/api/links/" + CODE + "/click"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value(ORIGINAL_URL));

        verify(clickStatsRecorder).recordClick(42L);
    }

}
