package uz.bekzod.moneytransfer.service;

import uz.bekzod.moneytransfer.dto.TransferResponse;

/** {@code repeated} is true if the idempotency key belongs to an earlier transfer. */
public record TransferResult(TransferResponse transfer, boolean repeated) {
}
