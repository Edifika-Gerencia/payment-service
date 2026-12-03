package com.edifika.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Abono registrado en el estado de cuenta bancario. */
@Entity
@Table(name = "bank_movements", indexes = @Index(name = "idx_bank_building", columnList = "building_id"))
@Getter @Setter
public class BankMovement {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private Long buildingId;
    @Column(nullable = false) private LocalDate movementDate;
    @Column(nullable = false, length = 250) private String description;
    @Column(length = 80) private String reference;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal amount;
    /** UNMATCHED | MATCHED */
    @Column(nullable = false, length = 20) private String status = "UNMATCHED";
    private Long paymentId;
    /** Liquidacion de Culqi conciliada con este abono (en lugar de un pago individual). */
    private Long settlementId;
    @Column(nullable = false) private LocalDateTime createdAt = LocalDateTime.now();
}
