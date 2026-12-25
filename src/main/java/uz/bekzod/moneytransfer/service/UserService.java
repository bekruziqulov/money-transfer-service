package uz.bekzod.moneytransfer.service;

import java.util.Locale;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import uz.bekzod.moneytransfer.dto.CreateUserRequest;
import uz.bekzod.moneytransfer.dto.UserResponse;
import uz.bekzod.moneytransfer.entity.User;
import uz.bekzod.moneytransfer.exception.UserNotFoundException;
import uz.bekzod.moneytransfer.exception.UsernameTakenException;
import uz.bekzod.moneytransfer.repository.UserRepository;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public UserResponse create(CreateUserRequest request) {
        String username = request.username().toLowerCase(Locale.ROOT);
        User user = new User(username, passwordEncoder.encode(request.password()));
        try {
            return UserResponse.from(userRepository.saveAndFlush(user));
        } catch (DataIntegrityViolationException e) {
            // The unique constraint also covers two registrations at the same moment
            throw new UsernameTakenException(username);
        }
    }

    public UserResponse get(long id) {
        return userRepository.findById(id)
                .map(UserResponse::from)
                .orElseThrow(() -> new UserNotFoundException(id));
    }
}
