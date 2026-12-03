package com.edifika.payment.online.infrastructure.external.culqi;

import com.edifika.payment.online.domain.exceptions.PaymentGatewayException;
import com.edifika.payment.online.domain.model.valueobjects.PaymentDeclineReason;
import com.edifika.payment.online.domain.services.PaymentGateway.ChargeRequest;
import com.edifika.payment.shared.domain.model.valueobjects.Money;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.net.ServerSocket;
import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.*;

@WireMockTest
class CulqiPaymentGatewayTest {
    private static final String KEY = "sk_test_dummy_for_tests";
    private CulqiPaymentGateway gateway;

    @BeforeEach
    void setUp(WireMockRuntimeInfo wm) {
        gateway = new CulqiPaymentGateway(new CulqiProperties(wm.getHttpBaseUrl(), KEY, Duration.ofSeconds(2), Duration.ofMillis(500)));
    }

    private static ChargeRequest request(String amount, String description) {
        return new ChargeRequest("tkn_test_123", Money.pen(new BigDecimal(amount)), "vecino@test.com", description, 7L, 15L, 101L);
    }

    @Test
    void approvedChargeReturnsIdLastFourAndBrand() {
        stubFor(post("/charges").willReturn(okJson("""
                {"object":"charge","id":"chr_test_ok","action_code":"AUTH",
                 "outcome":{"type":"venta_exitosa","code":"AUT0000","merchant_message":"La operacion de venta ha sido autorizada"},
                 "source":{"id":"tkn_test_123","card_number":"411111******1111","last_four":"1111","iin":{"card_brand":"Visa"}}}""")));

        var r = gateway.charge(request("250.50", "Edifika - Pago de deuda #15"));

        assertThat(r.approved()).isTrue();
        assertThat(r.providerTransactionId()).isEqualTo("chr_test_ok");
        assertThat(r.cardLastFour()).isEqualTo("1111");
        assertThat(r.cardBrand()).isEqualTo("Visa");
        verify(postRequestedFor(urlEqualTo("/charges"))
                .withHeader("Authorization", equalTo("Bearer " + KEY))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.amount", equalTo("25050")))
                .withRequestBody(matchingJsonPath("$.currency_code", equalTo("PEN")))
                .withRequestBody(matchingJsonPath("$.email", equalTo("vecino@test.com")))
                .withRequestBody(matchingJsonPath("$.source_id", equalTo("tkn_test_123")))
                .withRequestBody(matchingJsonPath("$.metadata.payment_id", equalTo("7")))
                .withRequestBody(matchingJsonPath("$.metadata.debt_id", equalTo("15")))
                .withRequestBody(matchingJsonPath("$.metadata.unit_id", equalTo("101"))));
    }

    @Test
    void amountIsSentInCents() {
        stubFor(post("/charges").willReturn(okJson("{\"id\":\"chr\",\"outcome\":{\"type\":\"venta_exitosa\"}}")));
        gateway.charge(request("10.00", "Pago"));
        verify(postRequestedFor(urlEqualTo("/charges")).withRequestBody(matchingJsonPath("$.amount", equalTo("1000"))));
    }

    @Test
    void descriptionIsTruncatedTo80() {
        stubFor(post("/charges").willReturn(okJson("{\"id\":\"chr\",\"outcome\":{\"type\":\"venta_exitosa\"}}")));
        String longDesc = "x".repeat(120);
        gateway.charge(request("10.00", longDesc));
        verify(postRequestedFor(urlEqualTo("/charges")).withRequestBody(matchingJsonPath("$.description", equalTo("x".repeat(80)))));
    }

    @Test
    void threeDSecureReviewIsDeclined() {
        stubFor(post("/charges").willReturn(okJson("{\"object\":\"charge\",\"id\":\"chr_3ds\",\"action_code\":\"REVIEW\"}")));
        var r = gateway.charge(request("10.00", "Pago"));
        assertThat(r.approved()).isFalse();
        assertThat(r.declineReason()).isEqualTo(PaymentDeclineReason.GENERIC_DECLINE);
    }

    @Test
    void otherSuccessfulResponseIsGenericDecline() {
        stubFor(post("/charges").willReturn(okJson("{\"id\":\"chr_x\",\"outcome\":{\"type\":\"otro\"}}")));
        assertThat(gateway.charge(request("10.00", "Pago")).declineReason()).isEqualTo(PaymentDeclineReason.GENERIC_DECLINE);
    }

    @ParameterizedTest
    @CsvSource({
            "insufficient_funds, INSUFFICIENT_FUNDS",
            "incorrect_cvv, INCORRECT_CVV",
            "invalid_cvv, INCORRECT_CVV",
            "contact_issuer, CONTACT_ISSUER",
            "issuer_decline_operation, CONTACT_ISSUER",
            "issuer_not_available, CONTACT_ISSUER",
            "stolen_card, CARD_NOT_ALLOWED",
            "lost_card, CARD_NOT_ALLOWED",
            "fraudulent, CARD_NOT_ALLOWED",
            "something_new, GENERIC_DECLINE"})
    void cardErrorsMapToDeclineReason(String declineCode, PaymentDeclineReason expected) {
        stubFor(post("/charges").willReturn(aResponse().withStatus(402).withHeader("Content-Type", "application/json").withBody("""
                {"object":"error","type":"card_error","charge_id":"chr_dec","code":"card_declined",
                 "decline_code":"%s","merchant_message":"Mensaje para el comercio","user_message":"Mensaje para el usuario"}"""
                .formatted(declineCode))));
        var r = gateway.charge(request("10.00", "Pago"));
        assertThat(r.approved()).isFalse();
        assertThat(r.declineReason()).isEqualTo(expected);
        assertThat(r.providerTransactionId()).isEqualTo("chr_dec");
        assertThat(r.responseMessage()).isEqualTo("Mensaje para el comercio");
    }

    @Test
    void cardErrorFallsBackToCodeWhenNoDeclineCode() {
        stubFor(post("/charges").willReturn(aResponse().withStatus(402).withHeader("Content-Type", "application/json")
                .withBody("{\"object\":\"error\",\"type\":\"card_error\",\"code\":\"insufficient_funds\"}")));
        assertThat(gateway.charge(request("10.00", "Pago")).declineReason()).isEqualTo(PaymentDeclineReason.INSUFFICIENT_FUNDS);
    }

    @Test
    void invalidKeyIsGatewayErrorNotCardDecline() {
        stubFor(post("/charges").willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/json")
                .withBody("{\"object\":\"error\",\"type\":\"authentication_error\",\"merchant_message\":\"Llave invalida\"}")));
        var r = gateway.charge(request("10.00", "Pago"));
        assertThat(r.approved()).isFalse();
        assertThat(r.declineReason()).isEqualTo(PaymentDeclineReason.GATEWAY_ERROR);
    }

    @Test
    void serverErrorThrowsNormalGatewayException() {
        stubFor(post("/charges").willReturn(serverError()));
        assertThatThrownBy(() -> gateway.charge(request("10.00", "Pago")))
                .isInstanceOfSatisfying(PaymentGatewayException.class, e -> assertThat(e.isOutcomeUnknown()).isFalse());
    }

    @Test
    void readTimeoutIsOutcomeUnknown() {
        stubFor(post("/charges").willReturn(okJson("{\"id\":\"chr\",\"outcome\":{\"type\":\"venta_exitosa\"}}").withFixedDelay(1500)));
        assertThatThrownBy(() -> gateway.charge(request("10.00", "Pago")))
                .isInstanceOfSatisfying(PaymentGatewayException.class, e -> assertThat(e.isOutcomeUnknown()).isTrue());
    }

    @Test
    void unreadableSuccessBodyIsOutcomeUnknown() {
        stubFor(post("/charges").willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody("{not json")));
        assertThatThrownBy(() -> gateway.charge(request("10.00", "Pago")))
                .isInstanceOfSatisfying(PaymentGatewayException.class, e -> assertThat(e.isOutcomeUnknown()).isTrue());
    }

    @Test
    void connectionRefusedThrowsNormalGatewayException() throws Exception {
        int port;
        try (var s = new ServerSocket(0)) { port = s.getLocalPort(); }
        var closed = new CulqiPaymentGateway(new CulqiProperties("http://localhost:" + port, KEY, Duration.ofSeconds(1), Duration.ofSeconds(1)));
        assertThatThrownBy(() -> closed.charge(request("10.00", "Pago")))
                .isInstanceOfSatisfying(PaymentGatewayException.class, e -> assertThat(e.isOutcomeUnknown()).isFalse());
    }

    @Test
    void missingSecretKeyPreventsStartup() {
        assertThatThrownBy(() -> new CulqiPaymentGateway(new CulqiProperties("http://x", "", Duration.ofSeconds(1), Duration.ofSeconds(1))))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void propertiesToStringHidesTheKey() {
        assertThat(new CulqiProperties("http://x", KEY, Duration.ofSeconds(1), Duration.ofSeconds(1)).toString()).doesNotContain(KEY);
    }
}
