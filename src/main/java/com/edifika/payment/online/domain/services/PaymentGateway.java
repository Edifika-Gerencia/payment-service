package com.edifika.payment.online.domain.services;

import com.edifika.payment.online.domain.model.valueobjects.PaymentDeclineReason;
import com.edifika.payment.shared.domain.model.valueobjects.Money;

/**
 * Puerto hacia la pasarela de pagos. El dominio y la saga solo conocen esta interfaz.
 * Un rechazo de tarjeta NO es excepcion (approved=false). Un error tecnico lanza PaymentGatewayException.
 */
public interface PaymentGateway {

    PaymentGatewayResult charge(ChargeRequest request);

    /** "CULQI" | "SIMULATED" */
    String providerName();

    record ChargeRequest(String sourceToken, Money amount, String payerEmail, String description,
                         Long paymentId, Long debtId, Long unitId) {}

    record PaymentGatewayResult(boolean approved, String providerTransactionId, PaymentDeclineReason declineReason,
                                String responseMessage, String cardLastFour, String cardBrand) {

        public static PaymentGatewayResult approved(String providerTransactionId, String responseMessage,
                                                    String cardLastFour, String cardBrand) {
            return new PaymentGatewayResult(true, providerTransactionId, null, responseMessage, cardLastFour, cardBrand);
        }

        public static PaymentGatewayResult declined(String providerTransactionId, PaymentDeclineReason reason, String responseMessage) {
            return new PaymentGatewayResult(false, providerTransactionId,
                    reason == null ? PaymentDeclineReason.GENERIC_DECLINE : reason, responseMessage, null, null);
        }
    }
}
