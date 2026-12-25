package uz.bekzod.moneytransfer.client;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.status;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uz.bekzod.moneytransfer.config.VendorClientConfig;
import uz.bekzod.moneytransfer.config.VendorProperties;

class VendorClientTests {

    private static final String PAYMENTS = "/api/v1/payments";
    private static final UUID REFERENCE = UUID.fromString("7f3c9a2e-5b1d-4e8a-9c6f-2d4b8e1a0f35");
    private static final Duration READ_TIMEOUT = Duration.ofMillis(500);

    @RegisterExtension
    static final WireMockExtension VENDOR = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private VendorClient vendorClient;

    @BeforeEach
    void createClient() {
        VendorProperties properties = new VendorProperties(
                URI.create(VENDOR.baseUrl()), Duration.ofSeconds(1), READ_TIMEOUT);
        vendorClient = new VendorClient(new VendorClientConfig().vendorRestClient(properties));
    }

    @Test
    void confirm_whenVendorApproves_thenSendsContractBodyAndReturnsApproved() {
        vendorAnswers(okJson(body(REFERENCE, "APPROVED")));

        assertThat(confirm()).isEqualTo(VendorDecision.APPROVED);
        VENDOR.verify(1, postRequestedFor(urlEqualTo(PAYMENTS)).withRequestBody(equalToJson("""
                {
                  "reference": "7f3c9a2e-5b1d-4e8a-9c6f-2d4b8e1a0f35",
                  "payer": "101",
                  "payee": "102",
                  "amount": 150000.00
                }
                """)));
    }

    @Test
    void confirm_whenVendorDeclines_thenReturnsDeclined() {
        vendorAnswers(okJson(body(REFERENCE, "DECLINED")));

        assertThat(confirm()).isEqualTo(VendorDecision.DECLINED);
    }

    @Test
    void confirm_whenVendorReturns400_thenReturnsInvalidRequest() {
        vendorAnswers(status(400).withBody("bad amount"));

        assertThat(confirm()).isEqualTo(VendorDecision.INVALID_REQUEST);
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 404, 500, 503})
    void confirm_whenVendorReturnsOtherError_thenReturnsUnknown(int status) {
        vendorAnswers(status(status));

        assertThat(confirm()).isEqualTo(VendorDecision.UNKNOWN);
    }

    @Test
    void confirm_whenVendorIsTooSlow_thenReturnsUnknown() {
        vendorAnswers(okJson(body(REFERENCE, "APPROVED")).withFixedDelay((int) READ_TIMEOUT.toMillis() * 3));

        assertThat(confirm()).isEqualTo(VendorDecision.UNKNOWN);
    }

    @Test
    void confirm_whenBodyArrivesTooSlowly_thenReturnsUnknown() {
        vendorAnswers(okJson(body(REFERENCE, "APPROVED"))
                .withChunkedDribbleDelay(5, (int) READ_TIMEOUT.toMillis() * 3));

        assertThat(confirm()).isEqualTo(VendorDecision.UNKNOWN);
    }

    @Test
    void confirm_whenConnectionBreaks_thenReturnsUnknown() {
        vendorAnswers(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER));

        assertThat(confirm()).isEqualTo(VendorDecision.UNKNOWN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "{not json", "{\"reference\": \"7f3c9a2e-5b1d-4e8a-9c6f-2d4b8e1a0f35\"}"})
    void confirm_whenBodyIsUnusable_thenReturnsUnknown(String body) {
        vendorAnswers(okJson(body));

        assertThat(confirm()).isEqualTo(VendorDecision.UNKNOWN);
    }

    @Test
    void confirm_whenStatusIsNotInContract_thenReturnsUnknown() {
        vendorAnswers(okJson(body(REFERENCE, "PROCESSING")));

        assertThat(confirm()).isEqualTo(VendorDecision.UNKNOWN);
    }

    @Test
    void confirm_whenAnswerIsForAnotherTransfer_thenReturnsUnknown() {
        vendorAnswers(okJson(body(UUID.randomUUID(), "APPROVED")));

        assertThat(confirm()).isEqualTo(VendorDecision.UNKNOWN);
    }

    private VendorDecision confirm() {
        return vendorClient.confirm(REFERENCE, 101, 102, new BigDecimal("150000.00"));
    }

    private void vendorAnswers(ResponseDefinitionBuilder response) {
        VENDOR.stubFor(post(PAYMENTS).willReturn(response));
    }

    private String body(UUID reference, String status) {
        return """
                {"reference": "%s", "status": "%s"}
                """.formatted(reference, status);
    }
}
