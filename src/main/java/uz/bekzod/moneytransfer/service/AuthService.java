package uz.bekzod.moneytransfer.service;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import uz.bekzod.moneytransfer.config.JwtProperties;
import uz.bekzod.moneytransfer.dto.LoginRequest;
import uz.bekzod.moneytransfer.dto.LoginResponse;
import uz.bekzod.moneytransfer.entity.User;
import uz.bekzod.moneytransfer.exception.InvalidCredentialsException;
import uz.bekzod.moneytransfer.repository.UserRepository;

@Service
public class AuthService {

    private static final String TOKEN_TYPE = "Bearer";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtEncoder jwtEncoder;
    private final JwtProperties jwtProperties;
    // Checked when the username is unknown, so the answer takes as long as for a wrong password
    private final String unknownUserHash;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                       JwtEncoder jwtEncoder, JwtProperties jwtProperties) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtEncoder = jwtEncoder;
        this.jwtProperties = jwtProperties;
        this.unknownUserHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    public LoginResponse login(LoginRequest request) {
        Optional<User> user = findUser(request.username());
        String hash = user.map(User::getPasswordHash).orElse(unknownUserHash);
        if (!passwordEncoder.matches(request.password(), hash) || user.isEmpty()) {
            throw new InvalidCredentialsException();
        }
        return new LoginResponse(issueToken(user.get().getId()), TOKEN_TYPE, jwtProperties.ttl().toSeconds());
    }

    private Optional<User> findUser(String username) {
        // PostgreSQL fails on a zero character in a query, and no username has one
        if (username.indexOf('\0') >= 0) {
            return Optional.empty();
        }
        return userRepository.findByUsername(username.toLowerCase(Locale.ROOT));
    }

    private String issueToken(long userId) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(String.valueOf(userId))
                .issuedAt(now)
                .expiresAt(now.plus(jwtProperties.ttl()))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
