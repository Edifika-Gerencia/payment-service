package com.edifika.payment.online.domain.exceptions;

/** HTTP 404 */
public class PaymentNotFoundException extends RuntimeException {
    public PaymentNotFoundException(Long id) { super("El pago no existe (#" + id + ")"); }
}
