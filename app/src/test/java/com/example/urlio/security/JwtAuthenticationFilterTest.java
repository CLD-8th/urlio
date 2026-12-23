
package com.example.urlio.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JwtAuthenticationFilterTest {

    private JwtTokenProvider jwtTokenProvider;
    private JwtAuthenticationFilter filter;
    private FilterChain filterChain;

    @BeforeEach
    void setUp() {
        jwtTokenProvider = mock(JwtTokenProvider.class);
        filter = new JwtAuthenticationFilter(jwtTokenProvider);
        filterChain = mock(FilterChain.class);

        SecurityContextHolder.clearContext();
    }

    @Test
    void 토큰이_없으면_인증하지_않고_다음_필터로_넘어간다() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertDoesNotThrow(() -> filter.doFilter(request, response, filterChain));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verifyNoInteractions(jwtTokenProvider);
        verify(filterChain).doFilter(request, response);
    }

    @Test
    void 유효하지_않은_토큰이면_인증하지_않는다() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer invalid-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        when(jwtTokenProvider.validateAccessToken("invalid-token"))
                .thenReturn(false);

        filter.doFilter(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(jwtTokenProvider).validateAccessToken("invalid-token");
        verify(jwtTokenProvider, never()).getUserId(anyString());
        verify(filterChain).doFilter(request, response);
    }

    @Test
    void 유효한_Access_Token이면_사용자_인증정보를_등록한다() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer valid-access-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        when(jwtTokenProvider.validateAccessToken("valid-access-token"))
                .thenReturn(true);
        when(jwtTokenProvider.getUserId("valid-access-token"))
                .thenReturn(10L);

        filter.doFilter(request, response, filterChain);

        var authentication = SecurityContextHolder.getContext().getAuthentication();

        assertNotNull(authentication);
        assertEquals(10L, authentication.getPrincipal());
        assertTrue(authentication.isAuthenticated());

        verify(jwtTokenProvider).validateAccessToken("valid-access-token");
        verify(jwtTokenProvider).getUserId("valid-access-token");
        verify(filterChain).doFilter(request, response);
    }

    @Test
    void Refresh_Token이면_인증정보를_등록하지_않는다() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer refresh-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        when(jwtTokenProvider.validateAccessToken("refresh-token"))
                .thenReturn(false);

        filter.doFilter(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(jwtTokenProvider).validateAccessToken("refresh-token");
        verify(jwtTokenProvider, never()).getUserId(anyString());
        verify(filterChain).doFilter(request, response);
    }

    @Test
    void 사용자_ID가_null이면_인증정보를_등록하지_않는다() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer valid-access-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        when(jwtTokenProvider.validateAccessToken("valid-access-token"))
                .thenReturn(true);
        when(jwtTokenProvider.getUserId("valid-access-token"))
                .thenReturn(null);

        filter.doFilter(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(jwtTokenProvider).getUserId("valid-access-token");
        verify(filterChain).doFilter(request, response);
    }
}
