package com.edifika.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Aviso de pago del residente ("ya transferi"): queda pendiente hasta que el administrador lo concilia con el banco. */
@Entity
@Table(name = "payment_notices", indexes = {@Index(name = "idx_notice_building", columnList = "building_id"), @Index(name = "idx_notice_unit", columnList = "unit_id")})
@Getter @Setter
public class PaymentNotice {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private Long buildingId;
    @Column(nullable = false) private Long unitId;
    @Column(nullable = false) private Long feeId;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal amount;
    @Column(nullable = false, length = 20) private String method;
    @Column(nullable = false, length = 80) private String operationNumber;
    @Column(nullable = false) private LocalDate paidDate;
    @Column(length = 300) private String note;
    /** PENDING | CONFIRMED | REJECTED */
    @Column(nullable = false, length = 20) private String status = "PENDING";
    @Column(nullable = false) private Long submittedBy;
    @Column(nullable = false) private LocalDateTime submittedAt = LocalDateTime.now();
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    @Column(length = 300) private String reviewNote;
    private Long paymentId;
    /** true si al confirmar se encontro el abono en el banco y quedo conciliado automaticamente. */
    private boolean reconciled;
}
