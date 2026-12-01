package com.edifika.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "water_readings", uniqueConstraints = @UniqueConstraint(name = "uk_reading_unit_period", columnNames = {"unit_id", "period"}))
@Getter @Setter
public class WaterReading {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private Long buildingId;
    @Column(nullable = false) private Long unitId;
    @Column(nullable = false, length = 7) private String period;
    @Column(nullable = false, precision = 12, scale = 3) private BigDecimal previousReading;
    @Column(nullable = false, precision = 12, scale = 3) private BigDecimal currentReading;
    @Column(nullable = false, precision = 12, scale = 3) private BigDecimal consumption;
    @Column(nullable = false, precision = 12, scale = 4) private BigDecimal pricePerM3;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal amount;
    private Long feeId;
    @Column(nullable = false) private LocalDate readingDate;
    @Column(nullable = false) private LocalDateTime createdAt = LocalDateTime.now();
}
