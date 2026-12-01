package com.edifika.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "expenses", indexes = @Index(name = "idx_exp_building", columnList = "building_id"))
@Getter @Setter
public class Expense {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private Long buildingId;
    /** SALARIES | MAINTENANCE | UTILITIES | CLEANING | SECURITY | INSURANCE | REPAIRS | ADMINISTRATIVE | OTHER */
    @Column(nullable = false, length = 20) private String category;
    @Column(nullable = false, length = 250) private String description;
    @Column(length = 120) private String supplier;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal amount;
    @Column(nullable = false) private LocalDate expenseDate;
    private Long documentId;
    @Column(nullable = false) private Long createdBy;
    @Column(nullable = false) private LocalDateTime createdAt = LocalDateTime.now();
}
