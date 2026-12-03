package com.edifika.payment.online.domain.exceptions;

/**
 * Error tecnico con la pasarela (HTTP 502). outcomeUnknown=true significa que el cargo PUDO haberse hecho
 * (timeout de lectura, respuesta ilegible): el intento queda en verificacion y no debe reintentarse.
 */
public class PaymentGatewayException extends RuntimeException {
    private final boolean outcomeUnknown;

    public PaymentGatewayException(String message) { this(message, null, false); }

    public PaymentGatewayException(String message, Throwable cause) { this(message, cause, false); }

    private PaymentGatewayException(String message, Throwable cause, boolean outcomeUnknown) {
        super(message, cause);
        this.outcomeUnknown = outcomeUnknown;
    }

    public static PaymentGatewayException outcomeUnknown(String message, Throwable cause) {
        return new PaymentGatewayException(message, cause, true);
    }

    public boolean isOutcomeUnknown() { return outcomeUnknown; }
}
