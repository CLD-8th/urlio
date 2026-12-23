
package com.example.urlio.auth;

import com.example.urlio.exception.UnauthorizedException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResult> login(
            @Valid @RequestBody LoginRequest request
    ) {
        LoginResult result = authService.login(
                request.loginId(),
                request.password()
        );

        return ResponseEntity.ok(result);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @Valid @RequestBody LogoutRequest request,
            Authentication authentication
    ) {
        // 인증 객체가 없거나 인증되지 않은 경우
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new UnauthorizedException("로그인이 필요합니다.");
        }

        // 인증된 사용자의 ID 확인
        Object principal = authentication.getPrincipal();

        if (!(principal instanceof Long userId)) {
            throw new UnauthorizedException("유효하지 않은 인증 정보입니다.");
        }

        authService.logout(
                userId,
                request.refreshToken()
        );

        return ResponseEntity.noContent().build();
    }

    public record LoginRequest(
            @NotBlank(message = "잘못된 요청입니다")
            String loginId,

            @NotBlank(message = "잘못된 요청입니다")
            String password
    ) {}

    public record LogoutRequest(
            @NotBlank(message = "잘못된 요청입니다")
            String refreshToken
    ) {}
}
