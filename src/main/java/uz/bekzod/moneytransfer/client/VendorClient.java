package uz.bekzod.moneytransfer.client;

import java.math.BigDecimal;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class VendorClient {

    private static final Logger log = LoggerFactory.getLogger(VendorClient.class);
    private static final String PAYMENTS_PATH = "/api/v1/payments";

    private final RestClient restClient;

    public VendorClient(RestClient vendorRestClient) {
        this.restClient = vendorRestClient;
    }

    /**
     * Asks the vendor to confirm a transfer. Safe to repeat: the vendor returns the first result
     * for the same reference.
     */
    public VendorDecision confirm(UUID reference, long payerId, long payeeId, BigDecimal amount) {
        VendorPaymentRequest request = new VendorPaymentRequest(
                reference, String.valueOf(payerId), String.valueOf(payeeId), amount);
        try {
            VendorPaymentResponse response = restClient.post()
                    .uri(PAYMENTS_PATH)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(VendorPaymentResponse.class);
            return toDecision(reference, response);
        } catch (HttpClientErrorException.BadRequest e) {
            log.error("Vendor rejected request for transfer {} as invalid: {}",
                    reference, e.getResponseBodyAsString());
            return VendorDecision.INVALID_REQUEST;
        } catch (RestClientException e) {
            log.warn("No clear answer from vendor for transfer {}: {}", reference, e.getMessage());
            return VendorDecision.UNKNOWN;
        }
    }

    private VendorDecision toDecision(UUID reference, VendorPaymentResponse response) {
        if (response == null || response.status() == null || !reference.equals(response.reference())) {
            log.warn("Unexpected vendor response for transfer {}: {}", reference, response);
            return VendorDecision.UNKNOWN;
        }
        return switch (response.status()) {
            case "APPROVED" -> VendorDecision.APPROVED;
            case "DECLINED" -> VendorDecision.DECLINED;
            default -> {
                log.warn("Unknown vendor status for transfer {}: {}", reference, response.status());
                yield VendorDecision.UNKNOWN;
            }
        };
    }
}
