package com.edifika.payment.online.infrastructure.external.simulated;

import com.edifika.payment.online.domain.model.valueobjects.PaymentDeclineReason;
import com.edifika.payment.online.domain.services.PaymentGateway.ChargeRequest;
import com.edifika.payment.shared.domain.model.valueobjects.Money;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class SimulatedPaymentGatewayTest {
    private final SimulatedPaymentGateway gateway = new SimulatedPaymentGateway();

    private static ChargeRequest req(String token) {
        return new ChargeRequest(token, Money.pen(new BigDecimal("50.00")), "a@b.com", "Pago", 1L, 2L, 3L);
    }

    @Test
    void visaTestCardIsApproved() {
        var r = gateway.charge(req("sim_4111111111111111"));
        assertThat(r.approved()).isTrue();
        assertThat(r.providerTransactionId()).startsWith("sim_chr_");
        assertThat(r.cardLastFour()).isEqualTo("1111");
        assertThat(r.cardBrand()).isEqualTo("Visa");
        assertThat(gateway.providerName()).isEqualTo("SIMULATED");
    }

    @ParameterizedTest
    @CsvSource({"sim_4000040000000008, INSUFFICIENT_FUNDS", "sim_4000020000000000, CARD_NOT_ALLOWED",
            "sim_4000030000000009, CARD_NOT_ALLOWED", "sim_5400020000000003, INCORRECT_CVV"})
    void declineCards(String token, PaymentDeclineReason reason) {
        var r = gateway.charge(req(token));
        assertThat(r.approved()).isFalse();
        assertThat(r.declineReason()).isEqualTo(reason);
    }

    @Test
    void anyOtherCardIsApprovedAndMastercardBrandDetected() {
        var r = gateway.charge(req("sim_5111111111111118"));
        assertThat(r.approved()).isTrue();
        assertThat(r.cardBrand()).isEqualTo("MasterCard");
    }
}
