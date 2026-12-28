package com.spendwise.service;

import com.spendwise.dto.request.LoginRequest;
import com.spendwise.dto.request.RegisterRequest;
import com.spendwise.repository.EmailVerificationTokenRepository;
import com.spendwise.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verifyNoInteractions;

@DatabaseBackedSpringTest
@TestPropertySource(properties = "app.auth.email-verification-required=false")
class AuthServiceDemoRegistrationTest {
    @Autowired private AuthService authService;
    @Autowired private UserRepository userRepository;
    @Autowired private EmailVerificationTokenRepository tokenRepository;
    @MockBean private JavaMailSender mailSender;

    @Test
    void explicitDemoModeAllowsLoginWithoutCreatingTokenOrSendingMail() {
        String id = UUID.randomUUID().toString();
        RegisterRequest request = RegisterRequest.builder()
                .username("demo_" + id)
                .name("Demo Registration Test")
                .email("demo_" + id + "@test.com")
                .phoneNumber("9" + id.replace("-", "").substring(0, 9))
                .password("password123")
                .build();

        long tokenCount = tokenRepository.count();
        var registration = authService.register(request);
        assertTrue(userRepository.findById(registration.getId()).orElseThrow().isEmailVerified());
        assertEquals(tokenCount, tokenRepository.count());
        assertNotNull(authService.login(LoginRequest.builder()
                .username(request.getUsername()).password(request.getPassword()).build()).getAuthToken());
        verifyNoInteractions(mailSender);
    }
}
