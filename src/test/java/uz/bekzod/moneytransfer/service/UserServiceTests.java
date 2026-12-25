package uz.bekzod.moneytransfer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import uz.bekzod.moneytransfer.dto.CreateUserRequest;
import uz.bekzod.moneytransfer.entity.User;
import uz.bekzod.moneytransfer.exception.UserNotFoundException;
import uz.bekzod.moneytransfer.exception.UsernameTakenException;
import uz.bekzod.moneytransfer.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class UserServiceTests {

    private static final CreateUserRequest REQUEST = new CreateUserRequest("Ali_1", "password123");

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private UserService userService;

    @Test
    void create_whenRequestIsValid_thenSavesLowercaseUsernameAndHash() {
        when(passwordEncoder.encode("password123")).thenReturn("hash");
        when(userRepository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));

        userService.create(REQUEST);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getUsername()).isEqualTo("ali_1");
        assertThat(saved.getValue().getPasswordHash()).isEqualTo("hash");
        assertThat(saved.getValue().getBalance()).isEqualByComparingTo("0");
    }

    @Test
    void create_whenUsernameIsTaken_thenThrows() {
        when(userRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));

        assertThatThrownBy(() -> userService.create(REQUEST)).isInstanceOf(UsernameTakenException.class);
    }

    @Test
    void get_whenUserDoesNotExist_thenThrows() {
        when(userRepository.findById(42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.get(42)).isInstanceOf(UserNotFoundException.class);
    }
}
