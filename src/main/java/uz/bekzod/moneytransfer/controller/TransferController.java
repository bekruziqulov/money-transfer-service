package uz.bekzod.moneytransfer.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uz.bekzod.moneytransfer.config.CurrentUserId;
import uz.bekzod.moneytransfer.dto.CreateTransferRequest;
import uz.bekzod.moneytransfer.dto.TransferResponse;
import uz.bekzod.moneytransfer.entity.TransferStatus;
import uz.bekzod.moneytransfer.service.TransferResult;
import uz.bekzod.moneytransfer.service.TransferService;

@RestController
@RequestMapping("/api/transfers")
public class TransferController {

    private final TransferService transferService;

    public TransferController(TransferService transferService) {
        this.transferService = transferService;
    }

    @Operation(summary = "Send money to another user",
            description = "Use a new Idempotency-Key for each transfer and the same key to repeat a request.")
    @ApiResponse(responseCode = "201", description = "Finished: COMPLETED or REJECTED", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "202", description = "No vendor answer yet: PENDING", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "200", description = "Repeated key: the first transfer", useReturnTypeSchema = true)
    @PostMapping
    public ResponseEntity<TransferResponse> create(
            @CurrentUserId Long senderId,
            @RequestHeader("Idempotency-Key")
            @NotBlank(message = "is required")
            @Size(max = 64, message = "must be at most 64 characters") String idempotencyKey,
            @Valid @RequestBody CreateTransferRequest request) {
        TransferResult result = transferService.create(senderId, idempotencyKey, request);
        TransferResponse transfer = result.transfer();
        return ResponseEntity.status(statusOf(result))
                .location(URI.create("/api/transfers/" + transfer.reference()))
                .body(transfer);
    }

    @Operation(summary = "Get a transfer you take part in",
            description = "The receiver sees the transfer only when it is COMPLETED.")
    @GetMapping("/{reference}")
    public TransferResponse get(@PathVariable UUID reference, @CurrentUserId Long userId) {
        return transferService.get(reference, userId);
    }

    private static HttpStatus statusOf(TransferResult result) {
        if (result.repeated()) {
            return HttpStatus.OK;
        }
        return result.transfer().status() == TransferStatus.PENDING ? HttpStatus.ACCEPTED : HttpStatus.CREATED;
    }
}
