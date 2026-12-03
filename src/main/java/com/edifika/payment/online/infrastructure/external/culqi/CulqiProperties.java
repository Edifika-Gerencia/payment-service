package com.edifika.payment.online.infrastructure.external.culqi;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** Configuracion de Culqi. La secret key llega solo desde el entorno (.env / variables), nunca del repositorio. */
@ConfigurationProperties(prefix = "culqi")
public record CulqiProperties(@DefaultValue("https://api.culqi.com/v2") String apiUrl,
                              @DefaultValue("") String secretKey,
                              @DefaultValue("5s") Duration connectTimeout,
                              @DefaultValue("15s") Duration readTimeout) {

    /** Evita que la llave aparezca en logs o en /actuator. */
    @Override
    public String toString() {
        return "CulqiProperties[apiUrl=" + apiUrl + ", secretKey=" + (secretKey == null || secretKey.isBlank() ? "<vacia>" : "<oculta>")
                + ", connectTimeout=" + connectTimeout + ", readTimeout=" + readTimeout + "]";
    }
}
