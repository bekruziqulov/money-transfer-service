package uz.bekzod.moneytransfer.client;

import java.math.BigDecimal;
import java.util.UUID;

record VendorPaymentRequest(UUID reference, String payer, String payee, BigDecimal amount) {
}
