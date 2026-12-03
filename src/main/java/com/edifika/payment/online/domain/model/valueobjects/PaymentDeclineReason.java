package com.edifika.payment.online.domain.model.valueobjects;

/** Motivo de rechazo con el mensaje que se muestra al usuario (nunca el mensaje tecnico de la pasarela). */
public enum PaymentDeclineReason {
    INSUFFICIENT_FUNDS("La tarjeta no tiene fondos suficientes."),
    INCORRECT_CVV("El código de seguridad (CVV) de la tarjeta es incorrecto."),
    CONTACT_ISSUER("Su banco no autorizó el pago. Comuníquese con su banco."),
    CARD_NOT_ALLOWED("No es posible procesar el pago con esta tarjeta. Utilice otra tarjeta."),
    GENERIC_DECLINE("El pago fue rechazado. Intente con otra tarjeta o método de pago."),
    GATEWAY_ERROR("No pudimos procesar el pago en este momento. Intente nuevamente más tarde.");

    private final String userMessage;

    PaymentDeclineReason(String userMessage) { this.userMessage = userMessage; }

    public String userMessage() { return userMessage; }
}
