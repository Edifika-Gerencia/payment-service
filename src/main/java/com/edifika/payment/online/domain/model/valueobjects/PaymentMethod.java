package com.edifika.payment.online.domain.model.valueobjects;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Metodos de pago en linea. Los pagos manuales (efectivo, transferencia, deposito) siguen por los flujos existentes
 * (registro del administrador y avisos de pago), por eso aqui solo existe la pasarela.
 */
public enum PaymentMethod {
    CULQI(true);

    private final boolean requiresGateway;

    PaymentMethod(boolean requiresGateway) { this.requiresGateway = requiresGateway; }

    public boolean requiresGateway() { return requiresGateway; }

    public static PaymentMethod fromValue(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("El metodo de pago es obligatorio");
        return Arrays.stream(values()).filter(m -> m.name().equalsIgnoreCase(value.trim())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Metodo de pago no soportado: " + value.trim() + ". Valores validos: "
                        + Arrays.stream(values()).map(Enum::name).collect(Collectors.joining(", "))));
    }
}
