package com.edifika.payment.shared.domain.model.valueobjects;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Monto con moneda (ISO 4217). Nunca negativo, maximo 2 decimales. */
public record Money(BigDecimal amount, String currency) {
    public Money {
        if (amount == null) throw new IllegalArgumentException("El monto es obligatorio");
        if (amount.signum() < 0) throw new IllegalArgumentException("El monto no puede ser negativo");
        if (amount.stripTrailingZeros().scale() > 2) throw new IllegalArgumentException("El monto admite maximo 2 decimales");
        if (currency == null || !currency.matches("[A-Z]{3}")) throw new IllegalArgumentException("Moneda invalida");
        amount = amount.setScale(2, RoundingMode.UNNECESSARY);
    }

    public static Money pen(BigDecimal amount) { return new Money(amount, "PEN"); }

    /** Unidades menores (centimos): S/ 10.00 -> 1000. */
    public long toMinorUnits() {
        return amount.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }
}
