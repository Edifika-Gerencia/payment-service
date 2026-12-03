package com.edifika.payment.online.interfaces.rest.resources;

public record DepositAccountResource(String bankName, String accountHolder, String accountNumberMasked) {}
