package uz.bekzod.moneytransfer.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class JwtPropertiesTests {

    private static final Duration TTL = Duration.ofHours(1);

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "1234567890123456789012345678901"})
    void constructor_whenSecretIsTooShort_thenThrows(String secret) {
        assertThatThrownBy(() -> new JwtProperties(secret, TTL)).hasMessageContaining("JWT_SECRET");
    }

    @Test
    void constructor_whenSecretHas32Bytes_thenAccepts() {
        assertThatCode(() -> new JwtProperties("x".repeat(32), TTL)).doesNotThrowAnyException();
    }
}
