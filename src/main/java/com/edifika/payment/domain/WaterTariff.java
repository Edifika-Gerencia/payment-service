package com.edifika.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

@Entity
@Table(name = "water_tariffs")
@Getter @Setter
public class WaterTariff {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, unique = true) private Long buildingId;
    @Column(nullable = false, precision = 12, scale = 4) private BigDecimal pricePerM3;
    @Column(nullable = false, precision = 12, scale = 2) private BigDecimal fixedCharge = BigDecimal.ZERO;
}
