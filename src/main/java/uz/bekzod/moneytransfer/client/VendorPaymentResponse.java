package uz.bekzod.moneytransfer.client;

import java.util.UUID;

record VendorPaymentResponse(UUID reference, String status) {
}
