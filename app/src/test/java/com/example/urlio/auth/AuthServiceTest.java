
package com.example.urlio.auth;

import com.example.urlio.user.User;
import com.example.urlio.exception.UnauthorizedException;
import com.example.urlio.user.UserRepository;
import com.example.urlio.security.JwtTokenProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuthServiceTest {

    private UserRepository userRepository;
    private PasswordEncoder passwordEncoder;
    private JwtTokenProvider jwtTokenProvider;
    private RefreshTokenService refreshTokenService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);

        jwtTokenProvider = spy(new JwtTokenProvider(
                "abcdefghijklmnopqrstuvwxyz123456",
                3600000,
                1209600000
        ));

        refreshTokenService = mock(RefreshTokenService.class);

        authService = new AuthService(
                userRepository,
                passwordEncoder,
                jwtTokenProvider,
                refreshTokenService
        );
    }

    @Test
    void 올바른_정보로_로그인하면_토큰을_발급하고_Refresh_Token을_저장한다() {

        User user = mock(User.class);

        when(userRepository.findByAccountId("testuser"))
                .thenReturn(Optional.of(user));

        when(passwordEncoder.matches("password123", "encodedPassword"))
                .thenReturn(true);

        when(user.getId()).thenReturn(1L);
        when(user.getAccountId()).thenReturn("testuser");
        when(user.getPassword()).thenReturn("encodedPassword");

        LoginResult result = authService.login(
                "testuser",
                "password123"
        );

        assertNotNull(result.accessToken());
        assertNotNull(result.refreshToken());

        assertTrue(jwtTokenProvider.validateAccessToken(result.accessToken()));
        assertTrue(jwtTokenProvider.validateRefreshToken(result.refreshToken()));

        verify(refreshTokenService).save(
                eq(1L),
                eq(result.refreshToken()),
                any(Duration.class)
        );
    }

    @Test
    void 존재하지_않는_계정이면_로그인에_실패한다() {

        when(userRepository.findByAccountId("unknown"))
                .thenReturn(Optional.empty());

        assertThrows(
                UnauthorizedException.class,
                () -> authService.login("unknown", "password123")
        );

        verify(refreshTokenService, never())
                .save(anyLong(), anyString(), any(Duration.class));
    }

    @Test
    void 비밀번호가_틀리면_로그인에_실패한다() {

        User user = mock(User.class);

        when(userRepository.findByAccountId("testuser"))
                .thenReturn(Optional.of(user));

        when(user.getPassword()).thenReturn("encodedPassword");

        when(passwordEncoder.matches("wrongPassword", "encodedPassword"))
                .thenReturn(false);

        assertThrows(
                UnauthorizedException.class,
                () -> authService.login("testuser", "wrongPassword")
        );

        verify(jwtTokenProvider, never())
                .createAccessToken(anyLong(), anyString());

        verify(refreshTokenService, never())
                .save(anyLong(), anyString(), any(Duration.class));
    }

    @Test
    void 올바른_Refresh_Token으로_로그아웃하면_Redis에서_삭제한다() {

        String refreshToken = jwtTokenProvider.createRefreshToken(
                1L,
                "testuser"
        );

        when(refreshTokenService.matches(1L, refreshToken))
                .thenReturn(true);

        authService.logout(1L, refreshToken);

        verify(refreshTokenService).delete(1L);
    }

    @Test
    void 다른_사용자의_Refresh_Token으로_로그아웃할_수_없다() {

        String refreshToken = jwtTokenProvider.createRefreshToken(
                2L,
                "otheruser"
        );

        assertThrows(
                UnauthorizedException.class,
                () -> authService.logout(1L, refreshToken)
        );

        verify(refreshTokenService, never()).delete(anyLong());
    }

    @Test
    void Redis에_저장된_토큰과_다르면_로그아웃에_실패한다() {

        String refreshToken = jwtTokenProvider.createRefreshToken(
                1L,
                "testuser"
        );

        when(refreshTokenService.matches(1L, refreshToken))
                .thenReturn(false);

        assertThrows(
                UnauthorizedException.class,
                () -> authService.logout(1L, refreshToken)
        );

        verify(refreshTokenService, never()).delete(anyLong());
    }

    @Test
    @SuppressWarnings("unchecked")
    void Redis_장애가_발생해도_로그인은_성공한다() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        doThrow(new DataAccessResourceFailureException("Redis unavailable"))
                .when(valueOps).set(anyString(), anyString(), any(Duration.class));

        AuthService degradedAuthService = new AuthService(
                userRepository,
                passwordEncoder,
                jwtTokenProvider,
                new RefreshTokenService(redisTemplate)
        );

        User user = mock(User.class);
        when(userRepository.findByAccountId("testuser")).thenReturn(Optional.of(user));
        when(user.getId()).thenReturn(1L);
        when(user.getAccountId()).thenReturn("testuser");
        when(user.getPassword()).thenReturn("encodedPassword");
        when(passwordEncoder.matches("password123", "encodedPassword")).thenReturn(true);

        LoginResult result = degradedAuthService.login("testuser", "password123");

        assertNotNull(result.accessToken());
        assertNotNull(result.refreshToken());
        assertEquals("testuser", result.loginId());
    }

    @Test
    @SuppressWarnings("unchecked")
    void Redis_장애_시_로그아웃은_503_대신_UnauthorizedException을_던진다() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString()))
                .thenThrow(new DataAccessResourceFailureException("Redis unavailable"));

        AuthService degradedAuthService = new AuthService(
                userRepository,
                passwordEncoder,
                jwtTokenProvider,
                new RefreshTokenService(redisTemplate)
        );

        String refreshToken = jwtTokenProvider.createRefreshToken(1L, "testuser");

        assertThrows(
                UnauthorizedException.class,
                () -> degradedAuthService.logout(1L, refreshToken)
        );
    }
}
