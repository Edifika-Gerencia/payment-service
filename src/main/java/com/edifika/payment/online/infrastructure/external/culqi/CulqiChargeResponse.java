package com.edifika.payment.online.infrastructure.external.culqi;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Respuesta 2xx de POST /charges. No se mapea el numero de tarjeta enmascarado. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CulqiChargeResponse(@JsonProperty("id") String id,
                                  @JsonProperty("object") String object,
                                  @JsonProperty("action_code") String actionCode,
                                  @JsonProperty("outcome") Outcome outcome,
                                  @JsonProperty("source") Source source) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Outcome(@JsonProperty("type") String type,
                          @JsonProperty("code") String code,
                          @JsonProperty("merchant_message") String merchantMessage) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Source(@JsonProperty("last_four") String lastFour,
                         @JsonProperty("iin") Iin iin) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Iin(@JsonProperty("card_brand") String cardBrand) {}
}
