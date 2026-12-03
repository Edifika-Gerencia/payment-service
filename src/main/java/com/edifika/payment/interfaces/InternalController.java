package com.edifika.payment.interfaces;

import com.edifika.payment.application.FeeService;
import com.edifika.payment.shared.exception.BusinessException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.Map;

/** Endpoints solo para otros microservicios (clave de servicio en X-Service-Key). No son para el frontend. */
@RestController
@RequestMapping("/api/v1/payments/internal")
public class InternalController {
    private final FeeService fees;
    private final byte[] key;

    public InternalController(FeeService fees, @Value("${internal.service-key:}") String key) {
        this.fees = fees;
        this.key = key.getBytes(StandardCharsets.UTF_8);
    }

    private void auth(String given) {
        if (key.length == 0 || given == null || !MessageDigest.isEqual(key, given.getBytes(StandardCharsets.UTF_8)))
            throw new BusinessException("No autorizado", 401);
    }

    public record ReservationFee(@NotNull Long buildingId, @NotNull Long unitId, @NotNull @DecimalMin("0.01") BigDecimal amount,
                                 @NotNull LocalDate date, @NotBlank @Size(max = 200) String description) {}

    public record CancelReservationFee(BigDecimal penalty, @Size(max = 200) String description) {}

    @PostMapping("/reservations/{reservationId}/fee")
    public Map<String, Object> create(@RequestHeader(value = "X-Service-Key", required = false) String k,
                                      @PathVariable Long reservationId, @Valid @RequestBody ReservationFee r) {
        auth(k);
        var f = fees.createReservationFee(reservationId, r.buildingId(), r.unitId(), r.amount(), r.date(), r.description());
        return Map.of("feeId", f.getId(), "status", f.getStatus());
    }

    /** Para reservation-service: "vecino con deuda no puede reservar". */
    @GetMapping("/units/{unitId}/debt-status")
    public FeeService.DebtStatus debtStatus(@RequestHeader(value = "X-Service-Key", required = false) String k, @PathVariable Long unitId) {
        auth(k);
        return fees.debtStatus(unitId);
    }

    @PostMapping("/reservations/{reservationId}/fee/cancel")
    public Map<String, Object> cancel(@RequestHeader(value = "X-Service-Key", required = false) String k,
                                      @PathVariable Long reservationId, @RequestBody CancelReservationFee r) {
        auth(k);
        boolean ok = fees.cancelReservationFee(reservationId, r.penalty(), r.description());
        return Map.of("cancelled", ok);
    }
}
