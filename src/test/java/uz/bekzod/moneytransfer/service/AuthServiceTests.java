package uz.bekzod.moneytransfer.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import uz.bekzod.moneytransfer.config.JwtProperties;
import uz.bekzod.moneytransfer.dto.LoginRequest;
import uz.bekzod.moneytransfer.exception.InvalidCredentialsException;
import uz.bekzod.moneytransfer.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class AuthServiceTests {

    private static final String UNKNOWN_USER_HASH = "hash-of-nobody";

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtEncoder jwtEncoder;

    @Test
    void login_whenUsernameIsUnknown_thenStillChecksPassword() {
        when(passwordEncoder.encode(anyString())).thenReturn(UNKNOWN_USER_HASH);
        when(userRepository.findByUsername("nobody")).thenReturn(Optional.empty());
        AuthService authService = new AuthService(userRepository, passwordEncoder, jwtEncoder,
                new JwtProperties("test-secret-that-is-at-least-32-bytes-long", Duration.ofHours(1)));

        assertThatThrownBy(() -> authService.login(new LoginRequest("Nobody", "password123")))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(passwordEncoder).matches("password123", UNKNOWN_USER_HASH);
    }
}
