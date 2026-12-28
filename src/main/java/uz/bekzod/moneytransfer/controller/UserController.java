package uz.bekzod.moneytransfer.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.bekzod.moneytransfer.config.CurrentUserId;
import uz.bekzod.moneytransfer.dto.CreateUserRequest;
import uz.bekzod.moneytransfer.dto.HistoryItem;
import uz.bekzod.moneytransfer.dto.PageResponse;
import uz.bekzod.moneytransfer.dto.UserResponse;
import uz.bekzod.moneytransfer.service.TransferService;
import uz.bekzod.moneytransfer.service.UserService;

@Tag(name = "Пользователи")
@RestController
@RequestMapping("/api/users")
public class UserController {

    private static final int MAX_PAGE = 1_000_000;
    private static final int MAX_PAGE_SIZE = 100;

    private final UserService userService;
    private final TransferService transferService;

    public UserController(UserService userService, TransferService transferService) {
        this.userService = userService;
        this.transferService = transferService;
    }

    @Operation(summary = "Создать пользователя с нулевым балансом")
    @ApiResponse(responseCode = "201", description = "Пользователь создан", useReturnTypeSchema = true)
    @SecurityRequirements
    @PostMapping
    public ResponseEntity<UserResponse> create(@Valid @RequestBody CreateUserRequest request) {
        UserResponse user = userService.create(request);
        return ResponseEntity.created(URI.create("/api/users/" + user.id())).body(user);
    }

    @Operation(summary = "Получить свои данные и баланс")
    @GetMapping("/{id}")
    public UserResponse get(@PathVariable long id, @CurrentUserId Long currentUserId) {
        return getSelf(id, currentUserId);
    }

    @Operation(summary = "Получить историю своих переводов, сначала новые",
            description = "Обе даты входят в интервал. Исходящий перевод относится к дню создания, входящий "
                    + "к дню, когда пришли деньги. Входящие переводы видны только в статусе COMPLETED.")
    @GetMapping("/{id}/history")
    public PageResponse<HistoryItem> history(
            @PathVariable long id,
            @CurrentUserId Long currentUserId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "must be at least {value}")
            @Max(value = MAX_PAGE, message = "must be at most {value}") int page,
            @RequestParam(defaultValue = "20")
            @Min(value = 1, message = "must be at least {value}")
            @Max(value = MAX_PAGE_SIZE, message = "must be at most {value}") int size) {
        getSelf(id, currentUserId);
        return transferService.history(id, from, to, page, size);
    }

    private UserResponse getSelf(long id, long currentUserId) {
        UserResponse user = userService.get(id);
        if (id != currentUserId) {
            throw new AccessDeniedException("User %d cannot read data of user %d".formatted(currentUserId, id));
        }
        return user;
    }
}
