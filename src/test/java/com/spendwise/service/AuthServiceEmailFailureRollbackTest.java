package com.spendwise.service;

import com.spendwise.dto.request.LoginRequest;
import com.spendwise.dto.request.RegisterRequest;
import com.spendwise.exception.EmailExceptions.EmailNotVerifiedException;
import com.spendwise.repository.EmailVerificationTokenRepository;
import com.spendwise.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@DatabaseBackedSpringTest
class AuthServiceEmailFailureRollbackTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private EmailVerificationTokenService tokenService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EmailVerificationTokenRepository emailVerificationTokenRepository;

    @MockBean
    private JavaMailSender mailSender;

    @Test
    void registrationEmailFailure_shouldRollbackUserAndVerificationToken() {

        String uniqueId = UUID.randomUUID().toString();

        String username = "email_failure_" + uniqueId;
        String email = "email_failure_" + uniqueId + "@test.com";
        String phoneNumber = "9" + uniqueId.replace("-", "").substring(0, 9);

        RegisterRequest request = RegisterRequest.builder()
                .username(username)
                .name("Email Failure Test")
                .email(email)
                .phoneNumber(phoneNumber)
                .password("password123")
                .build();

        doThrow(new RuntimeException("SMTP unavailable"))
                .when(mailSender)
                .send(any(SimpleMailMessage.class));

        long tokensBefore = emailVerificationTokenRepository.count();
        assertThrows(
                RuntimeException.class,
                () -> authService.register(request)
        );
        verify(mailSender).send(any(SimpleMailMessage.class));
        assertEquals(tokensBefore, emailVerificationTokenRepository.count());

        assertEquals(
                0,
                userRepository.findByUsername(username).stream().count()
        );

        assertEquals(
                0,
                userRepository.findByEmail(email).stream().count()
        );
    }

    @Test
    void defaultRegistrationRequiresVerificationBeforeLogin() {
        String id = UUID.randomUUID().toString();
        RegisterRequest request = RegisterRequest.builder()
                .username("verify_" + id)
                .name("Verification Test")
                .email("verify_" + id + "@test.com")
                .phoneNumber("9" + id.replace("-", "").substring(0, 9))
                .password("password123")
                .build();

        var registration = authService.register(request);
        assertFalse(userRepository.findById(registration.getId()).orElseThrow().isEmailVerified());
        assertEquals(1, emailVerificationTokenRepository.findByUserIdAndUsedFalse(registration.getId()).size());

        ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(mail.capture());
        assertEquals(request.getEmail(), mail.getValue().getTo()[0]);
        String link = mail.getValue().getText().lines()
                .filter(line -> line.contains("/api/v1/auth/verify-email?token="))
                .findFirst().orElseThrow();
        String token = java.net.URI.create(link).getQuery().substring("token=".length());

        LoginRequest login = LoginRequest.builder().username(request.getUsername()).password(request.getPassword()).build();
        assertThrows(EmailNotVerifiedException.class, () -> authService.login(login));
        tokenService.verifyToken(token);
        assertNotNull(authService.login(login).getAuthToken());
        assertEquals(0, emailVerificationTokenRepository.findByUserIdAndUsedFalse(registration.getId()).size());
    }
}
