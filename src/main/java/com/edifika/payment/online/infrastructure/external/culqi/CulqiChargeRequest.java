package com.edifika.payment.online.infrastructure.external.culqi;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/** Body de POST /charges (snake_case). amount en centimos. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CulqiChargeRequest(@JsonProperty("amount") long amount,
                                 @JsonProperty("currency_code") String currencyCode,
                                 @JsonProperty("email") String email,
                                 @JsonProperty("source_id") String sourceId,
                                 @JsonProperty("description") String description,
                                 @JsonProperty("metadata") Map<String, String> metadata) {
    public static final int MAX_DESCRIPTION = 80;

    public static String truncateDescription(String description) {
        if (description == null) return null;
        return description.length() <= MAX_DESCRIPTION ? description : description.substring(0, MAX_DESCRIPTION);
    }
}
