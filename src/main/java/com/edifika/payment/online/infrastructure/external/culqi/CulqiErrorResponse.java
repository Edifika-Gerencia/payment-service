package com.edifika.payment.online.infrastructure.external.culqi;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Respuesta 4xx de Culqi. merchant_message solo se guarda para auditoria; nunca se muestra al usuario. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CulqiErrorResponse(@JsonProperty("object") String object,
                                 @JsonProperty("type") String type,
                                 @JsonProperty("charge_id") String chargeId,
                                 @JsonProperty("code") String code,
                                 @JsonProperty("decline_code") String declineCode,
                                 @JsonProperty("merchant_message") String merchantMessage) {

    public boolean isCardError() {
        return "card_error".equalsIgnoreCase(type) || (declineCode != null && !declineCode.isBlank());
    }
}
