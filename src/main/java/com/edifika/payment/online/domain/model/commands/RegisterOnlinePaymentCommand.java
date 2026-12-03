package com.edifika.payment.online.domain.model.commands;

import com.edifika.payment.online.domain.model.valueobjects.PaymentMethod;
import com.edifika.payment.shared.domain.model.valueobjects.Email;

/**
 * Pagar una cuota en linea. El cliente nunca envia el monto: se toma del saldo de la cuota en BD.
 * feeId es la "deuda" de la especificacion (debtId).
 */
public record RegisterOnlinePaymentCommand(Long feeId, Long userId, PaymentMethod paymentMethod, String idempotencyKey,
                                           String gatewayToken, String payerEmail) {
    public static final int MAX_IDEMPOTENCY_KEY = 100;

    public RegisterOnlinePaymentCommand {
        if (feeId == null || feeId <= 0) throw new IllegalArgumentException("La cuota (debtId) es obligatoria");
        if (userId == null) throw new IllegalArgumentException("El usuario es obligatorio");
        if (paymentMethod == null) throw new IllegalArgumentException("El metodo de pago es obligatorio");
        if (idempotencyKey == null || idempotencyKey.isBlank()) throw new IllegalArgumentException("El header Idempotency-Key es obligatorio");
        idempotencyKey = idempotencyKey.trim();
        if (idempotencyKey.length() > MAX_IDEMPOTENCY_KEY)
            throw new IllegalArgumentException("Idempotency-Key admite maximo " + MAX_IDEMPOTENCY_KEY + " caracteres");
        if (paymentMethod.requiresGateway()) {
            if (gatewayToken == null || gatewayToken.isBlank()) throw new IllegalArgumentException("El token de la tarjeta (culqiToken) es obligatorio");
            gatewayToken = gatewayToken.trim();
            payerEmail = new Email(payerEmail).value();
        }
    }
}
