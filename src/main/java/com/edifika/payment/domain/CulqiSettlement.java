package com.edifika.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Liquidacion (simulada) de Culqi: agrupa pagos CULQI de un edificio que "llegan" netos de comision a la cuenta
 * referencial del edificio. Los montos son los del reporte de Culqi que ingresa el ADMIN; no se calculan.
 */
@Entity
@Table(name = "culqi_settlements", indexes = @Index(name = "idx_settlement_building", columnList = "building_id"))
@Getter @Setter
public class CulqiSettlement {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "building_id", nullable = false) private Long buildingId;
    @Column(nullable = false) private LocalDate settlementDate;
    @Column(length = 80) private String culqiReference;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal grossAmount;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal commissionAmount;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal igvAmount;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal netAmount;
    @Column(nullable = false) private int paymentCount;
    /** PENDING | MATCHED */
    @Column(nullable = false, length = 20) private String status = "PENDING";
    private Long bankMovementId;
    /** Gasto (comision + IGV) creado al conciliar. */
    private Long expenseId;
    @Column(nullable = false) private Long createdBy;
    @Column(nullable = false) private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime matchedAt;
}
