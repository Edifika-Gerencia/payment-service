package com.edifika.payment.online.domain.model.valueobjects;

/** Copia de la cuenta de deposito (referencial) del edificio al momento del pago. */
public record DepositAccountSnapshot(String bankName, String accountHolder, String accountNumberMasked) {}
