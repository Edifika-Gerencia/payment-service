package com.edifika.payment.online.interfaces.rest.resources;

import com.fasterxml.jackson.annotation.JsonAlias;
import io.swagger.v3.oas.annotations.media.Schema;

/** Body de POST /api/v1/payments/online. El monto NO se envia: sale del saldo de la cuota. */
public record CreateOnlinePaymentResource(
        @Schema(description = "Id de la cuota a pagar (tambien se acepta feeId)", example = "15") @JsonAlias("feeId") Long debtId,
        @Schema(description = "Metodo de pago", example = "CULQI") String paymentMethod,
        @Schema(description = "Token de la tarjeta generado por Culqi.js / Culqi Checkout con la llave publica", example = "tkn_test_xxx") String culqiToken,
        @Schema(description = "Solo si el JWT no trae el email del usuario") String email) {}
