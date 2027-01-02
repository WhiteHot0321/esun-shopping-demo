package com.esun.shop.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.esun.shop.dto.AuthResponse;
import com.esun.shop.dto.ChangePasswordRequest;
import com.esun.shop.dto.ForgotPasswordRequest;
import com.esun.shop.dto.LoginRequest;
import com.esun.shop.dto.RegisterRequest;
import com.esun.shop.dto.ResetPasswordRequest;
import com.esun.shop.exception.BusinessException;
import com.esun.shop.model.Member;
import com.esun.shop.model.PasswordResetToken;
import com.esun.shop.repository.MemberRepository;
import com.esun.shop.repository.PasswordResetTokenRepository;
import com.esun.shop.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCrypt;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link AuthService}. MemberRepository, PasswordResetTokenRepository and
 * JwtService are mocked so these exercise only the service's own logic (duplicate-email check,
 * password hashing/verification, email normalization) - mirrors ProductServiceTest/OrderServiceTest.
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @Mock
    private JwtService jwtService;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(memberRepository, passwordResetTokenRepository, jwtService);
    }

    @Test
    void register_newEmail_hashesPasswordAndReturnsToken() {
        RegisterRequest request = new RegisterRequest();
        request.setEmail("User@Example.com");
        request.setPassword("s3cret-pw");

        when(memberRepository.findByEmail("user@example.com")).thenReturn(null);
        Member saved = new Member();
        saved.setId(1L);
        saved.setEmail("user@example.com");
        when(memberRepository.insert(eq("user@example.com"), anyString())).thenReturn(saved);
        when(jwtService.generateToken("user@example.com", Member.Role.BUYER, 0)).thenReturn("jwt-token");

        AuthResponse response = authService.register(request);

        assertThat(response.getToken()).isEqualTo("jwt-token");
        assertThat(response.getEmail()).isEqualTo("user@example.com");
        assertThat(response.getRole()).isEqualTo(Member.Role.BUYER);

        ArgumentCaptor<String> hashCaptor = ArgumentCaptor.forClass(String.class);
        verify(memberRepository).insert(eq("user@example.com"), hashCaptor.capture());
        // Password is BCrypt-hashed, never stored in plaintext.
        assertThat(hashCaptor.getValue()).isNotEqualTo("s3cret-pw");
        assertThat(BCrypt.checkpw("s3cret-pw", hashCaptor.getValue())).isTrue();
    }

    @Test
    void register_duplicateEmail_returns409AndDoesNotInsert() {
        RegisterRequest request = new RegisterRequest();
        request.setEmail("dup@example.com");
        request.setPassword("password123");

        Member existing = new Member();
        existing.setEmail("dup@example.com");
        when(memberRepository.findByEmail("dup@example.com")).thenReturn(existing);

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));

        verify(memberRepository, never()).insert(anyString(), anyString());
    }

    @Test
    void login_disabledAccount_isForbiddenAndIssuesNoToken() {
        LoginRequest request = new LoginRequest();
        request.setEmail("user@example.com");
        request.setPassword("correct-pw");
        Member member = new Member();
        member.setEmail("user@example.com");
        member.setStatus(Member.Status.DISABLED);
        member.setPasswordHash(BCrypt.hashpw("correct-pw", BCrypt.gensalt()));
        when(memberRepository.findByEmail("user@example.com")).thenReturn(member);

        assertThatThrownBy(() -> authService.login(request))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(jwtService, never()).generateToken(anyString(), any(), anyInt());
    }

    @Test
    void login_correctPassword_returnsToken() {
        LoginRequest request = new LoginRequest();
        request.setEmail("user@example.com");
        request.setPassword("correct-pw");

        Member member = new Member();
        member.setEmail("user@example.com");
        member.setPasswordHash(BCrypt.hashpw("correct-pw", BCrypt.gensalt()));
        when(memberRepository.findByEmail("user@example.com")).thenReturn(member);
        when(jwtService.generateToken("user@example.com", Member.Role.BUYER, 0)).thenReturn("jwt-token");

        AuthResponse response = authService.login(request);

        assertThat(response.getToken()).isEqualTo("jwt-token");
        assertThat(response.getEmail()).isEqualTo("user@example.com");
        assertThat(response.getRole()).isEqualTo(Member.Role.BUYER);
    }

    @Test
    void login_wrongPassword_returns401() {
        LoginRequest request = new LoginRequest();
        request.setEmail("user@example.com");
        request.setPassword("wrong-pw");

        Member member = new Member();
        member.setEmail("user@example.com");
        member.setPasswordHash(BCrypt.hashpw("correct-pw", BCrypt.gensalt()));
        when(memberRepository.findByEmail("user@example.com")).thenReturn(member);

        assertThatThrownBy(() -> authService.login(request))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void login_unknownEmail_returns401SameAsWrongPassword() {
        LoginRequest request = new LoginRequest();
        request.setEmail("nobody@example.com");
        request.setPassword("whatever");

        when(memberRepository.findByEmail("nobody@example.com")).thenReturn(null);

        // Same status/message as a wrong password, to avoid leaking which emails are registered.
        assertThatThrownBy(() -> authService.login(request))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void forgotPassword_knownEmail_createsResetToken() {
        ForgotPasswordRequest request = new ForgotPasswordRequest();
        request.setEmail("User@Example.com");

        Member member = new Member();
        member.setId(1L);
        member.setEmail("user@example.com");
        when(memberRepository.findByEmail("user@example.com")).thenReturn(member);

        authService.forgotPassword(request);

        ArgumentCaptor<String> hashCaptor = ArgumentCaptor.forClass(String.class);
        verify(passwordResetTokenRepository).createForMember(eq(1L), hashCaptor.capture(), any(LocalDateTime.class));
        // A SHA-256 hash (64 hex chars) is stored, never the raw token itself.
        assertThat(hashCaptor.getValue()).hasSize(64).matches("[0-9a-f]+");
    }

    /** Whoever can read the log could otherwise reset any account, including an ADMIN, for 30 minutes. */
    @Test
    void forgotPassword_neverLogsTheRawTokenAtAnyLevel() {
        ForgotPasswordRequest request = new ForgotPasswordRequest();
        request.setEmail("user@example.com");
        Member member = new Member();
        member.setId(42L);
        member.setEmail("user@example.com");
        when(memberRepository.findByEmail("user@example.com")).thenReturn(member);

        Logger logger = (Logger) LoggerFactory.getLogger(AuthService.class);
        Level originalLevel = logger.getLevel();
        ListAppender<ILoggingEvent> logged = new ListAppender<>();
        logged.start();
        logger.setLevel(Level.TRACE);
        logger.addAppender(logged);
        try {
            authService.forgotPassword(request);
        } finally {
            logger.detachAppender(logged);
            logger.setLevel(originalLevel);
        }

        // The event stays traceable by member id, without the token (64 hex characters) or the email address.
        assertThat(logged.list).extracting(ILoggingEvent::getFormattedMessage)
                .anySatisfy(message -> assertThat(message).contains("member_id=42"))
                .allSatisfy(message -> assertThat(message)
                        .doesNotContainPattern("[0-9a-fA-F]{64}")
                        .doesNotContain("user@example.com"));
    }

    @Test
    void forgotPassword_unknownEmail_doesNotCreateTokenOrThrow() {
        ForgotPasswordRequest request = new ForgotPasswordRequest();
        request.setEmail("nobody@example.com");
        when(memberRepository.findByEmail("nobody@example.com")).thenReturn(null);

        // Same outward behavior (no exception) as a known email, to avoid account enumeration.
        authService.forgotPassword(request);

        verify(passwordResetTokenRepository, never()).createForMember(anyLong(), anyString(), any(LocalDateTime.class));
    }

    @Test
    void resetPassword_validToken_updatesPasswordAndMarksTokenUsed() {
        ResetPasswordRequest request = new ResetPasswordRequest();
        request.setToken("raw-token-value");
        request.setNewPassword("new-password123");

        PasswordResetToken token = new PasswordResetToken();
        token.setId(9L);
        token.setMemberId(1L);
        when(passwordResetTokenRepository.findValidByTokenHashForUpdate(anyString())).thenReturn(token);
        when(passwordResetTokenRepository.markUsedIfUnusedAndUnexpired(9L)).thenReturn(1);

        authService.resetPassword(request);

        ArgumentCaptor<String> hashCaptor = ArgumentCaptor.forClass(String.class);
        verify(memberRepository).updatePasswordAndBumpVersion(eq(1L), hashCaptor.capture());
        assertThat(BCrypt.checkpw("new-password123", hashCaptor.getValue())).isTrue();
        verify(passwordResetTokenRepository).markUsedIfUnusedAndUnexpired(9L);
    }

    @Test
    void resetPassword_invalidOrExpiredToken_returns400AndDoesNotUpdate() {
        ResetPasswordRequest request = new ResetPasswordRequest();
        request.setToken("bad-token");
        request.setNewPassword("new-password123");
        when(passwordResetTokenRepository.findValidByTokenHashForUpdate(anyString())).thenReturn(null);

        assertThatThrownBy(() -> authService.resetPassword(request))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(memberRepository, never()).updatePasswordAndBumpVersion(anyLong(), anyString());
    }

    @Test
    void resetPassword_tokenConsumptionLost_returns400AndDoesNotUpdate() {
        ResetPasswordRequest request = new ResetPasswordRequest();
        request.setToken("raw-token-value");
        request.setNewPassword("new-password123");

        PasswordResetToken token = new PasswordResetToken();
        token.setId(9L);
        token.setMemberId(1L);
        when(passwordResetTokenRepository.findValidByTokenHashForUpdate(anyString())).thenReturn(token);
        when(passwordResetTokenRepository.markUsedIfUnusedAndUnexpired(9L)).thenReturn(0);

        assertThatThrownBy(() -> authService.resetPassword(request))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(memberRepository, never()).updatePasswordAndBumpVersion(anyLong(), anyString());
    }

    @Test
    void changePassword_correctCurrentPassword_updatesHashAndReturnsTokenOfTheNewVersion() {
        ChangePasswordRequest request = new ChangePasswordRequest();
        request.setCurrentPassword("correct-pw");
        request.setNewPassword("brand-new-pw");

        Member member = new Member();
        member.setId(1L);
        member.setEmail("user@example.com");
        member.setRole(Member.Role.BUYER);
        member.setTokenVersion(4);
        member.setPasswordHash(BCrypt.hashpw("correct-pw", BCrypt.gensalt()));
        when(memberRepository.findByEmail("user@example.com")).thenReturn(member);

        when(memberRepository.findByIdForUpdate(1L)).thenReturn(member);
        when(jwtService.generateToken("user@example.com", Member.Role.BUYER, 5)).thenReturn("fresh-token");

        AuthResponse response = authService.changePassword("user@example.com", request);

        assertThat(response.getToken()).isEqualTo("fresh-token");
        ArgumentCaptor<String> hashCaptor = ArgumentCaptor.forClass(String.class);
        verify(memberRepository).updatePasswordAndBumpVersion(eq(1L), hashCaptor.capture());
        assertThat(BCrypt.checkpw("brand-new-pw", hashCaptor.getValue())).isTrue();
    }

    @Test
    void changePassword_wrongCurrentPassword_returns400AndDoesNotUpdate() {
        ChangePasswordRequest request = new ChangePasswordRequest();
        request.setCurrentPassword("wrong-pw");
        request.setNewPassword("brand-new-pw");

        Member member = new Member();
        member.setId(1L);
        member.setEmail("user@example.com");
        member.setPasswordHash(BCrypt.hashpw("correct-pw", BCrypt.gensalt()));
        when(memberRepository.findByEmail("user@example.com")).thenReturn(member);

        when(memberRepository.findByIdForUpdate(1L)).thenReturn(member);

        // 400, not 401 - the JWT is still valid; only the submitted current-password field is
        // wrong. A 401 here would trip api.js's global "session expired" interceptor and force
        // logout the caller over a mistyped password instead of showing a field error.
        assertThatThrownBy(() -> authService.changePassword("user@example.com", request))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(memberRepository, never()).updatePasswordAndBumpVersion(anyLong(), anyString());
    }
}
