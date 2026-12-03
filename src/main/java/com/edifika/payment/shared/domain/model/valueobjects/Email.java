package com.edifika.payment.shared.domain.model.valueobjects;

import java.util.regex.Pattern;

public record Email(String value) {
    /** Sin espacios (se valida aparte), una sola @ y un punto en el dominio. */
    private static final Pattern RE = Pattern.compile("^[^@ ]+@[^@ ]+[.][^@ ]+$");

    public Email {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("El email es obligatorio");
        value = value.trim();
        if (!isValid(value)) throw new IllegalArgumentException("El email no es valido");
    }

    public static boolean isValid(String value) {
        if (value == null) return false;
        String v = value.trim();
        return v.length() <= 254 && v.chars().noneMatch(Character::isWhitespace) && RE.matcher(v).matches();
    }
}
