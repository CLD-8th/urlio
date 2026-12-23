
package com.example.urlio.auth;

import com.example.urlio.user.User;
import com.example.urlio.exception.UnauthorizedException;
import com.example.urlio.user.UserRepository;
import com.example.urlio.security.JwtTokenProvider;
import io.jsonwebtoken.Claims;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final RefreshTokenService refreshTokenService;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenProvider jwtTokenProvider,
            RefreshTokenService refreshTokenService
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.refreshTokenService = refreshTokenService;
    }

    public LoginResult login(String accountId, String rawPassword) {
        User user = userRepository.findByAccountId(accountId)
                .orElseThrow(() ->
                        new UnauthorizedException(
                                "아이디 또는 비밀번호가 올바르지 않습니다."
                        )
                );

        if (!passwordEncoder.matches(rawPassword, user.getPassword())) {
            throw new UnauthorizedException(
                    "아이디 또는 비밀번호가 올바르지 않습니다."
            );
        }

        String accessToken = jwtTokenProvider.createAccessToken(
                user.getId(),
                user.getAccountId()
        );

        String refreshToken = jwtTokenProvider.createRefreshToken(
                user.getId(),
                user.getAccountId()
        );

        Claims claims = jwtTokenProvider.getClaims(refreshToken);
        Date expiration = claims.getExpiration();

        Duration ttl = Duration.between(
                Instant.now(),
                expiration.toInstant()
        );

        if (ttl.isNegative() || ttl.isZero()) {
            throw new IllegalStateException(
                    "Refresh Token의 만료 시간이 올바르지 않습니다."
            );
        }

        // 같은 사용자로 다시 로그인하면 기존 Refresh Token을 교체합니다.
        refreshTokenService.save(
                user.getId(),
                refreshToken,
                ttl
        );

        return new LoginResult(
                accessToken,
                refreshToken,
                user.getAccountId()
        );
    }

    public void logout(Long userId, String refreshToken) {
        if (userId == null
                || !jwtTokenProvider.validateRefreshToken(refreshToken)) {
            throw new UnauthorizedException(
                    "유효하지 않은 Refresh Token입니다."
            );
        }

        Long tokenUserId = jwtTokenProvider.getUserId(refreshToken);

        if (!userId.equals(tokenUserId)) {
            throw new UnauthorizedException(
                    "Refresh Token 사용자가 일치하지 않습니다."
            );
        }

        if (!refreshTokenService.matches(userId, refreshToken)) {
            throw new UnauthorizedException(
                    "이미 로그아웃되었거나 유효하지 않은 Refresh Token입니다."
            );
        }

        refreshTokenService.delete(userId);
    }
}
