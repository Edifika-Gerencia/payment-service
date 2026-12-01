package com.edifika.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Cuota de mantenimiento (u otro cargo) de un departamento para un periodo. */
@Entity
@Table(name = "fees",
        // la unicidad (unidad, periodo, tipo) se garantiza con indices parciales: ver FeeIndexMigration
        indexes = {@Index(name = "idx_fee_building", columnList = "building_id"), @Index(name = "idx_fee_unit", columnList = "unit_id")})
@Getter @Setter
public class Fee {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private Long buildingId;
    @Column(nullable = false) private Long unitId;
    /** Periodo YYYY-MM */
    @Column(nullable = false, length = 7) private String period;
    /** MAINTENANCE | WATER | EXTRAORDINARY | RESERVATION | OTHER */
    @Column(name = "fee_type", nullable = false, length = 20) private String type;
    @Column(length = 200) private String description;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal amount;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal paidAmount = BigDecimal.ZERO;
    @Column(nullable = false) private LocalDate dueDate;
    /** PENDING | PARTIAL | PAID | CANCELLED */
    @Column(nullable = false, length = 20) private String status = "PENDING";
    /** Id de origen en otro servicio (p. ej. la reserva que genero este cobro). */
    private Long referenceId;
    @Column(nullable = false) private LocalDateTime createdAt = LocalDateTime.now();
    @Version private Long version;

    public BigDecimal getBalance() { return amount.subtract(paidAmount); }

    public void recalculateStatus() {
        if ("CANCELLED".equals(status)) return;
        if (paidAmount.signum() <= 0) status = "PENDING";
        else if (paidAmount.compareTo(amount) >= 0) status = "PAID";
        else status = "PARTIAL";
    }
}
