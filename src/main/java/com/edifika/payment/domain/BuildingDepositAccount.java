package com.edifika.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Cuenta bancaria REFERENCIAL (simulada, proyecto academico) donde "se deposita" lo que pagan los vecinos del edificio.
 * Una por edificio.
 */
@Entity
@Table(name = "building_deposit_accounts",
        uniqueConstraints = @UniqueConstraint(name = "uk_deposit_account_building", columnNames = "building_id"))
@Getter @Setter
public class BuildingDepositAccount {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "building_id", nullable = false) private Long buildingId;
    @Column(nullable = false, length = 80) private String bankName;
    @Column(nullable = false, length = 150) private String accountHolder;
    @Column(nullable = false, length = 30) private String accountNumber;
    @Column(length = 30) private String cci;
    @Column(nullable = false, length = 3) private String currency = "PEN";
    @Column(nullable = false) private LocalDateTime updatedAt = LocalDateTime.now();

    /** ****1234 */
    public static String mask(String number) {
        if (number == null || number.isBlank()) return null;
        String digits = number.replaceAll("[^0-9A-Za-z]", "");
        return "****" + (digits.length() <= 4 ? digits : digits.substring(digits.length() - 4));
    }

    public String getAccountNumberMasked() { return mask(accountNumber); }
}
