package com.edifika.payment.online.domain.model.aggregates;

import com.edifika.payment.online.domain.model.entities.PaymentTransaction;
import com.edifika.payment.online.domain.model.valueobjects.*;
import com.edifika.payment.shared.domain.model.valueobjects.Money;
import jakarta.persistence.*;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Intento de pago en linea de una cuota. No toca la cuota ni crea pagos mientras esta en curso:
 * solo al aprobarse se registra el Payment (REGISTERED) y el recibo, y aqui se guarda su id.
 */
@Entity
@Table(name = "online_payment_attempts",
        uniqueConstraints = @UniqueConstraint(name = "uk_online_attempt_idempotency_key", columnNames = "idempotency_key"),
        indexes = {@Index(name = "idx_online_attempt_fee", columnList = "fee_id"),
                   @Index(name = "idx_online_attempt_user", columnList = "user_id"),
                   @Index(name = "idx_online_attempt_building", columnList = "building_id")})
@Getter
public class OnlinePaymentAttempt {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "idempotency_key", nullable = false, length = 100) private String idempotencyKey;
    @Column(name = "fee_id", nullable = false) private Long feeId;
    @Column(name = "user_id", nullable = false) private Long userId;
    @Column(nullable = false) private Long unitId;
    @Column(name = "building_id", nullable = false) private Long buildingId;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal amount;
    @Column(nullable = false, length = 3) private String currency;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private PaymentMethod paymentMethod;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 25) private OnlinePaymentStatus status;
    @Enumerated(EnumType.STRING) @Column(length = 30) private PaymentDeclineReason declineReason;
    /** Pago (y recibo) creado al aprobarse. */
    private Long paymentId;
    private Long receiptId;
    @Column(length = 80) private String depositBankName;
    @Column(length = 150) private String depositAccountHolder;
    @Column(length = 40) private String depositAccountMasked;
    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @JoinColumn(name = "attempt_id")
    @OrderBy("id ASC")
    private List<PaymentTransaction> transactions = new ArrayList<>();
    @Column(nullable = false) private LocalDateTime createdAt = LocalDateTime.now();
    @Column(nullable = false) private LocalDateTime updatedAt = LocalDateTime.now();
    @Version private Long version;

    protected OnlinePaymentAttempt() {}

    public static OnlinePaymentAttempt start(String idempotencyKey, Long feeId, Long userId, Long unitId, Long buildingId,
                                             Money amount, PaymentMethod method, DepositAccountSnapshot deposit) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) throw new IllegalArgumentException("La Idempotency-Key es obligatoria");
        if (feeId == null || userId == null || unitId == null || buildingId == null)
            throw new IllegalArgumentException("Cuota, usuario, departamento y edificio son obligatorios");
        if (amount == null || amount.amount().signum() <= 0) throw new IllegalArgumentException("El monto debe ser mayor que 0");
        if (method == null) throw new IllegalArgumentException("El metodo de pago es obligatorio");
        if (deposit == null) throw new IllegalArgumentException("La cuenta de deposito es obligatoria");
        var a = new OnlinePaymentAttempt();
        a.idempotencyKey = idempotencyKey;
        a.feeId = feeId;
        a.userId = userId;
        a.unitId = unitId;
        a.buildingId = buildingId;
        a.amount = amount.amount();
        a.currency = amount.currency();
        a.paymentMethod = method;
        a.status = OnlinePaymentStatus.PROCESSING;
        a.depositBankName = deposit.bankName();
        a.depositAccountHolder = deposit.accountHolder();
        a.depositAccountMasked = deposit.accountNumberMasked();
        return a;
    }

    /** Mismo intento = misma cuota, mismo usuario y mismo metodo (se devuelve sin volver a cobrar). */
    public boolean isSameRequest(Long feeId, Long userId, PaymentMethod method) {
        return this.feeId.equals(feeId) && this.userId.equals(userId) && this.paymentMethod == method;
    }

    public boolean isActive() { return OnlinePaymentStatus.activeStatuses().contains(status); }

    public Money money() { return new Money(amount, currency); }

    public DepositAccountSnapshot depositSnapshot() {
        return new DepositAccountSnapshot(depositBankName, depositAccountHolder, depositAccountMasked);
    }

    public void approve(Long paymentId, Long receiptId, PaymentTransaction transaction) {
        requireActive();
        if (paymentId == null) throw new IllegalArgumentException("El pago aprobado debe tener paymentId");
        this.paymentId = paymentId;
        this.receiptId = receiptId;
        this.declineReason = null;
        this.status = OnlinePaymentStatus.APPROVED;
        add(transaction);
    }

    public void reject(PaymentDeclineReason reason, PaymentTransaction transaction) {
        requireActive();
        this.declineReason = reason == null ? PaymentDeclineReason.GENERIC_DECLINE : reason;
        this.status = OnlinePaymentStatus.REJECTED;
        add(transaction);
    }

    /** No se sabe si la pasarela cobro: queda bloqueado hasta que el administrador lo verifique. */
    public void markPendingVerification(PaymentTransaction transaction) {
        requireActive();
        this.status = OnlinePaymentStatus.PENDING_VERIFICATION;
        add(transaction);
    }

    public Optional<PaymentTransaction> latestTransaction() {
        return transactions.isEmpty() ? Optional.empty() : Optional.of(transactions.get(transactions.size() - 1));
    }

    /** Ultima transaccion con id de la pasarela (para auditoria y para la confirmacion manual). */
    public Optional<PaymentTransaction> latestWithProviderId() {
        for (int i = transactions.size() - 1; i >= 0; i--)
            if (transactions.get(i).getProviderTransactionId() != null) return Optional.of(transactions.get(i));
        return Optional.empty();
    }

    private void requireActive() {
        if (!isActive()) throw new IllegalStateException("El pago en linea ya fue " + (status == OnlinePaymentStatus.APPROVED ? "aprobado" : "rechazado"));
    }

    private void add(PaymentTransaction t) {
        if (t != null) transactions.add(t);
        this.updatedAt = LocalDateTime.now();
    }
}
