package com.edifika.payment.online.domain.exceptions;

/** HTTP 409: la cuota esta pagada, anulada o sin saldo. */
public class DebtAlreadyPaidException extends RuntimeException {
    public DebtAlreadyPaidException(String message) { super(message); }
}
