
package com.example.urlio.user;

import com.example.urlio.exception.InvalidRequestException;
import com.example.urlio.exception.ConflictException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public User signup(String loginId, String rawPassword, String passwordConfirm) {

        if (!rawPassword.equals(passwordConfirm)) {
            throw new InvalidRequestException("비밀번호가 일치하지 않습니다");
        }

        if (userRepository.existsByAccountId(loginId)) {
            throw new ConflictException("이미 사용 중인 아이디입니다.");
        }

        String encodedPassword = passwordEncoder.encode(rawPassword);
        User user = new User(loginId, encodedPassword);

        try {
            return userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("이미 사용 중인 아이디입니다.");
        }
    }
}
