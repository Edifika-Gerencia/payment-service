package com.edifika.payment.online.domain.model.entities;

import com.edifika.payment.online.domain.model.valueobjects.PaymentDeclineReason;
import com.edifika.payment.online.domain.model.valueobjects.TransactionStatus;
import jakarta.persistence.*;
import lombok.Getter;

import java.time.LocalDateTime;

/** Llamada a la pasarela (o decision manual del administrador) asociada a un intento de pago en linea. */
@Entity
@Table(name = "payment_transactions", indexes = @Index(name = "idx_ptx_provider_tx", columnList = "provider_transaction_id"))
@Getter
public class PaymentTransaction {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 20) private String provider;
    @Column(name = "provider_transaction_id", length = 100) private String providerTransactionId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 10) private TransactionStatus status;
    @Enumerated(EnumType.STRING) @Column(length = 30) private PaymentDeclineReason declineReason;
    /** Mensaje de la pasarela, solo para auditoria. Nunca se devuelve al usuario. */
    @Column(length = 300) private String responseMessage;
    @Column(length = 4) private String cardLastFour;
    @Column(length = 30) private String cardBrand;
    @Column(nullable = false) private LocalDateTime createdAt = LocalDateTime.now();

    protected PaymentTransaction() {}

    private PaymentTransaction(String provider, String providerTransactionId, TransactionStatus status,
                               PaymentDeclineReason declineReason, String responseMessage) {
        if (provider == null || provider.isBlank()) throw new IllegalArgumentException("El proveedor es obligatorio");
        this.provider = provider;
        this.providerTransactionId = truncate(providerTransactionId, 100);
        this.status = status;
        this.declineReason = declineReason;
        this.responseMessage = truncate(responseMessage, 300);
    }

    public static PaymentTransaction success(String provider, String providerTransactionId, String responseMessage) {
        return new PaymentTransaction(provider, providerTransactionId, TransactionStatus.SUCCESS, null, responseMessage);
    }

    public static PaymentTransaction failed(String provider, String providerTransactionId, PaymentDeclineReason reason, String responseMessage) {
        return new PaymentTransaction(provider, providerTransactionId, TransactionStatus.FAILED,
                reason == null ? PaymentDeclineReason.GENERIC_DECLINE : reason, responseMessage);
    }

    public static PaymentTransaction pending(String provider, String providerTransactionId, String responseMessage) {
        return new PaymentTransaction(provider, providerTransactionId, TransactionStatus.PENDING, null, responseMessage);
    }

    public PaymentTransaction recordCard(String lastFour, String brand) {
        this.cardLastFour = lastFour != null && lastFour.matches("\\d{4}") ? lastFour : null;
        this.cardBrand = truncate(brand, 30);
        return this;
    }

    private static String truncate(String s, int max) {
        return s == null ? null : s.length() <= max ? s : s.substring(0, max);
    }
}
