package com.edifika.payment.online.domain.model.commands;

/** Decision del administrador sobre un pago en verificacion. */
public record ConfirmOnlinePaymentCommand(Long attemptId, boolean approve, String provider, String providerTransactionId,
                                          String responseMessage) {
    public ConfirmOnlinePaymentCommand {
        if (attemptId == null) throw new IllegalArgumentException("El pago es obligatorio");
        if (provider != null && provider.length() > 20) throw new IllegalArgumentException("provider admite maximo 20 caracteres");
        if (providerTransactionId != null && providerTransactionId.length() > 100)
            throw new IllegalArgumentException("providerTransactionId admite maximo 100 caracteres");
        if (responseMessage != null && responseMessage.length() > 300)
            throw new IllegalArgumentException("responseMessage admite maximo 300 caracteres");
    }
}
