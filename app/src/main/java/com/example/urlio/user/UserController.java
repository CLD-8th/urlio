
package com.example.urlio.user;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Map;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @PostMapping
    public ResponseEntity<?> signup(
            @Valid @RequestBody SignupRequest request
    ) {

        User user = userService.signup(
                request.loginId(),
                request.password(),
                request.passwordConfirm()
        );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(Map.of(
                        "id", user.getId(),
                        "loginId", user.getAccountId()
                ));
    }

    public record SignupRequest(

            @NotBlank(message = "아이디를 입력해 주세요.")
            @Pattern(
                    regexp = "^[A-Za-z0-9]{4,20}$",
                    message = "아이디는 영문과 숫자 4~20자로 입력해 주세요."
            )
            String loginId,

            @NotBlank(message = "비밀번호를 입력해 주세요.")
            @Size(min = 8, message = "비밀번호는 8자 이상 입력해 주세요.")
            String password,

            @NotBlank(message = "비밀번호 확인을 입력해 주세요.")
            String passwordConfirm

    ) {
    }
}