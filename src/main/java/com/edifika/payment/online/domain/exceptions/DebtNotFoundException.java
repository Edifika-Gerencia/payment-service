package com.edifika.payment.online.domain.exceptions;

/** HTTP 404 */
public class DebtNotFoundException extends RuntimeException {
    public DebtNotFoundException(Long id) { super("La cuota no existe (#" + id + ")"); }
}
