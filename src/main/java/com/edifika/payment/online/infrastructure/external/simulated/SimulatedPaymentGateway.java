package com.edifika.payment.online.infrastructure.external.simulated;

import com.edifika.payment.online.domain.model.valueobjects.PaymentDeclineReason;
import com.edifika.payment.online.domain.services.PaymentGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Pasarela simulada para desarrollo y demos. Token: sim_<numero de tarjeta de prueba de Culqi>. */
@Component
@ConditionalOnProperty(name = "payment.gateway.provider", havingValue = "simulated")
public class SimulatedPaymentGateway implements PaymentGateway {
    private static final Logger LOG = LoggerFactory.getLogger(SimulatedPaymentGateway.class);

    public SimulatedPaymentGateway() {
        LOG.warn("PASARELA SIMULADA ACTIVA (payment.gateway.provider=simulated): no se realizan cobros reales");
    }

    @Override
    public String providerName() { return "SIMULATED"; }

    @Override
    public PaymentGatewayResult charge(ChargeRequest request) {
        String card = request.sourceToken() != null && request.sourceToken().startsWith("sim_")
                ? request.sourceToken().substring(4) : (request.sourceToken() == null ? "" : request.sourceToken());
        String txId = "sim_chr_" + UUID.randomUUID();
        PaymentDeclineReason reason = switch (card) {
            case "4000040000000008" -> PaymentDeclineReason.INSUFFICIENT_FUNDS;
            case "4000020000000000", "4000030000000009" -> PaymentDeclineReason.CARD_NOT_ALLOWED;
            case "5400020000000003" -> PaymentDeclineReason.INCORRECT_CVV;
            default -> null;
        };
        if (reason != null) return PaymentGatewayResult.declined(txId, reason, "Simulado: " + reason.name());
        String last4 = card.length() >= 4 && card.substring(card.length() - 4).matches("\\d{4}") ? card.substring(card.length() - 4) : null;
        String brand = card.startsWith("4") ? "Visa" : card.startsWith("5") ? "MasterCard" : null;
        return PaymentGatewayResult.approved(txId, "Simulado: venta exitosa", last4, brand);
    }
}
