package com.edifika.payment.online.interfaces.rest.resources;

/** Body opcional de PUT /online/{id}/confirm y /reject. */
public record ConfirmOnlinePaymentResource(String provider, String providerTransactionId, String responseMessage) {}
