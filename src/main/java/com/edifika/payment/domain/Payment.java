package com.edifika.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "payments", indexes = {@Index(name = "idx_pay_fee", columnList = "fee_id"), @Index(name = "idx_pay_building", columnList = "building_id")})
@Getter @Setter
public class Payment {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private Long feeId;
    @Column(nullable = false) private Long buildingId;
    @Column(nullable = false) private Long unitId;
    /** Usuario que registro el pago */
    @Column(nullable = false) private Long registeredBy;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal amount;
    /** CASH | TRANSFER | DEPOSIT | CARD | YAPE_PLIN | CULQI (pago en linea aprobado) */
    @Column(nullable = false, length = 20) private String method;
    @Column(length = 80) private String reference;
    @Column(nullable = false) private LocalDate paymentDate;
    /** REGISTERED | VOIDED */
    @Column(nullable = false, length = 20) private String status = "REGISTERED";
    private Long receiptId;
    @Column(nullable = false) private boolean reconciled = false;
    @Column(length = 300) private String notes;
    @Column(length = 300) private String voidReason;
    @Column(nullable = false) private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime voidedAt;
    // ---- Solo pagos en linea (CULQI); null en pagos manuales y en los anteriores ----
    @Column(length = 4) private String cardLastFour;
    @Column(length = 30) private String cardBrand;
    @Column(length = 80) private String depositBankName;
    @Column(length = 150) private String depositAccountHolder;
    @Column(length = 40) private String depositAccountMasked;
    /** Liquidacion de Culqi que incluye este pago (conciliacion). */
    private Long settlementId;
}
