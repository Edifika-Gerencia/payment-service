package com.edifika.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.Set;

/**
 * Motivo por el que un departamento tiene deuda. Se guarda el historial: cada registro o cambio crea una fila nueva y
 * solo una por unidad queda vigente (isCurrent). Al quedar la unidad sin deuda el vigente se cierra.
 */
@Entity
@Table(name = "debt_reasons", indexes = {
        @Index(name = "idx_debt_reason_unit", columnList = "unit_id, is_current"),
        @Index(name = "idx_debt_reason_building", columnList = "building_id, is_current")})
@Getter @Setter
public class DebtReason {
    public static final Set<String> CATEGORIES = Set.of("FALTA_DE_LIQUIDEZ", "DESACUERDO_CON_EL_COBRO", "OLVIDO",
            "VIAJE_O_AUSENCIA", "PROBLEMA_CON_EL_PAGO", "OTRO");
    public static final String ADMIN = "ADMIN";
    public static final String RESIDENT = "RESIDENT";

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "building_id", nullable = false) private Long buildingId;
    @Column(name = "unit_id", nullable = false) private Long unitId;
    @Column(nullable = false, length = 30) private String category;
    @Column(length = 500) private String comment;
    /** ADMIN | RESIDENT: quien lo registro. */
    @Column(nullable = false, length = 10) private String source;
    @Column(name = "is_current", nullable = false) private boolean current = true;
    @Column(name = "created_by", nullable = false) private Long createdBy;
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt = now();
    @Column(name = "updated_at", nullable = false) private LocalDateTime updatedAt = now();

    /** Hora de Peru: se muestra tal cual al admin y al residente (el contenedor corre en UTC). */
    public static final java.time.ZoneId ZONE = java.time.ZoneId.of("America/Lima");
    public static LocalDateTime now() { return LocalDateTime.now(ZONE); }
    @Version private Long version;
}
