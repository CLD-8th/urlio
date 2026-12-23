package com.example.urlio.user;

import com.example.urlio.exception.ConflictException;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.example.urlio.exception.InvalidRequestException;
import org.springframework.dao.DataIntegrityViolationException;

class UserServiceTest {

    @Test
    void 회원가입에_성공하면_암호화된_비밀번호로_사용자를_저장한다() {
        UserRepository userRepository = mock(UserRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);

        when(userRepository.existsByAccountId("urlio123"))
                .thenReturn(false);

        when(passwordEncoder.encode("mypassword123"))
                .thenReturn("암호화된비밀번호");

        User savedUser = new User("urlio123", "암호화된비밀번호");

        when(userRepository.saveAndFlush(any(User.class)))
                .thenReturn(savedUser);

        UserService userService = new UserService(
                userRepository,
                passwordEncoder
        );

        User result = userService.signup("urlio123", "mypassword123", "mypassword123");

        assertEquals("urlio123", result.getAccountId());
        assertEquals("암호화된비밀번호", result.getPassword());

        verify(userRepository).saveAndFlush(argThat(user ->
                user.getAccountId().equals("urlio123")
                        && user.getPassword().equals("암호화된비밀번호")
        ));
    }

    @Test
    void 이미_존재하는_아이디로_가입하면_ConflictException을_던진다() {
        UserRepository userRepository = mock(UserRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);

        when(userRepository.existsByAccountId("urlio123"))
                .thenReturn(true);

        UserService userService = new UserService(
                userRepository,
                passwordEncoder
        );

        assertThrows(
                ConflictException.class,
                () -> userService.signup("urlio123", "mypassword123", "mypassword123")
        );

        verify(passwordEncoder, never()).encode(anyString());
        verify(userRepository, never()).saveAndFlush(any(User.class));
    }

    @Test
    void 비밀번호와_비밀번호_확인이_다르면_InvalidRequestException을_던진다() {
        UserRepository userRepository = mock(UserRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);

        UserService userService = new UserService(
                userRepository,
                passwordEncoder
        );

        assertThrows(
                InvalidRequestException.class,
                () -> userService.signup(
                        "urlio123",
                        "mypassword123",
                        "differentpassword"
                )
        );

        verify(userRepository, never()).saveAndFlush(any(User.class));
        verify(passwordEncoder, never()).encode(anyString());
    }
    @Test
    void 동시_가입으로_아이디_중복_예외가_발생하면_ConflictException을_던진다() {
        UserRepository userRepository = mock(UserRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);

        when(userRepository.existsByAccountId("urlio123"))
                .thenReturn(false);

        when(passwordEncoder.encode("mypassword123"))
                .thenReturn("암호화된비밀번호");

        when(userRepository.saveAndFlush(any(User.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate account ID"));

        UserService userService = new UserService(
                userRepository,
                passwordEncoder
        );

        assertThrows(
                ConflictException.class,
                () -> userService.signup(
                        "urlio123",
                        "mypassword123",
                        "mypassword123"
                )
        );
    }
}