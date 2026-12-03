package com.edifika.payment.online.interfaces.rest.transform;

import com.edifika.payment.online.domain.model.aggregates.OnlinePaymentAttempt;
import com.edifika.payment.online.domain.model.valueobjects.OnlinePaymentStatus;
import com.edifika.payment.online.interfaces.rest.resources.DepositAccountResource;
import com.edifika.payment.online.interfaces.rest.resources.OnlinePaymentResource;

public final class OnlinePaymentResourceAssembler {
    private OnlinePaymentResourceAssembler() {}

    public static OnlinePaymentResource toResource(OnlinePaymentAttempt a, String receiptNumber, boolean replayed) {
        // solo la transaccion exitosa trae id de operacion y tarjeta que se muestran al usuario
        var ok = a.getStatus() == OnlinePaymentStatus.APPROVED ? a.latestTransaction().orElse(null) : null;
        return new OnlinePaymentResource(a.getId(), a.getFeeId(), a.getUserId(), a.getUnitId(), a.getBuildingId(), a.getAmount(),
                a.getCurrency(), a.getCreatedAt(), a.getPaymentMethod().name(), a.getStatus().name(),
                a.getDeclineReason() == null ? null : a.getDeclineReason().name(),
                a.getDeclineReason() == null ? null : a.getDeclineReason().userMessage(),
                a.getPaymentId(), a.getReceiptId(), receiptNumber,
                ok == null ? null : ok.getProviderTransactionId(),
                ok == null ? null : ok.getCardLastFour(), ok == null ? null : ok.getCardBrand(),
                a.getDepositBankName() == null ? null
                        : new DepositAccountResource(a.getDepositBankName(), a.getDepositAccountHolder(), a.getDepositAccountMasked()),
                replayed);
    }

}
