package com.edifika.payment.online.domain.exceptions;

/** HTTP 409: la cuota ya tiene un pago en linea en curso o en verificacion. */
public class PaymentAlreadyInProgressException extends RuntimeException {
    public static final String MESSAGE = "La cuota tiene un pago en línea en proceso o en verificación. Espere a que termine antes de registrar otro pago.";

    public PaymentAlreadyInProgressException() { super(MESSAGE); }
}
