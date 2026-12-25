package uz.bekzod.moneytransfer.controller;

import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uz.bekzod.moneytransfer.config.CurrentUserId;
import uz.bekzod.moneytransfer.dto.CreateUserRequest;
import uz.bekzod.moneytransfer.dto.UserResponse;
import uz.bekzod.moneytransfer.service.UserService;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @PostMapping
    public ResponseEntity<UserResponse> create(@Valid @RequestBody CreateUserRequest request) {
        UserResponse user = userService.create(request);
        return ResponseEntity.created(URI.create("/api/users/" + user.id())).body(user);
    }

    @GetMapping("/{id}")
    public UserResponse get(@PathVariable long id, @CurrentUserId Long currentUserId) {
        UserResponse user = userService.get(id);
        requireSelf(id, currentUserId);
        return user;
    }

    private void requireSelf(long id, long currentUserId) {
        if (id != currentUserId) {
            throw new AccessDeniedException("User %d cannot read data of user %d".formatted(currentUserId, id));
        }
    }
}
