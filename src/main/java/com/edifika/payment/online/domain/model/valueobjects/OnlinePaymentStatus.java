package com.edifika.payment.online.domain.model.valueobjects;

import java.util.List;

/** Estado de un intento de pago en linea. Solo APPROVED genera un Payment (REGISTERED) en la cuota. */
public enum OnlinePaymentStatus {
    PROCESSING, PENDING_VERIFICATION, APPROVED, REJECTED;

    /** Estados que bloquean otro cobro sobre la misma cuota. */
    public static List<OnlinePaymentStatus> activeStatuses() { return List.of(PROCESSING, PENDING_VERIFICATION); }

    public boolean isFinal() { return this == APPROVED || this == REJECTED; }
}
