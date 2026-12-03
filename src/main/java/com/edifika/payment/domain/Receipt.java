package com.edifika.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "receipts")
@Getter @Setter
public class Receipt {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(unique = true, length = 20) private String number;
    @Column(nullable = false) private Long paymentId;
    @Column(nullable = false) private Long feeId;
    @Column(nullable = false) private Long buildingId;
    @Column(nullable = false) private Long unitId;
    @Column(nullable = false, length = 7) private String period;
    @Column(length = 250) private String concept;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal amount;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal balanceAfter;
    @Column(length = 20) private String method;
    /** ISSUED | VOIDED */
    @Column(nullable = false, length = 20) private String status = "ISSUED";
    @Column(nullable = false) private LocalDateTime issuedAt = LocalDateTime.now();
    // ---- Cuenta de deposito referencial del edificio (solo pagos en linea; null en los demas) ----
    @Column(length = 80) private String depositBankName;
    @Column(length = 150) private String depositAccountHolder;
    @Column(length = 40) private String depositAccountMasked;
}
