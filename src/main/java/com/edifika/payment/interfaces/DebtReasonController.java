package com.edifika.payment.interfaces;

import com.edifika.payment.application.DebtReasonService;
import com.edifika.payment.interfaces.Dtos.DebtReasonRequest;
import com.edifika.payment.interfaces.Dtos.DebtReasonView;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Motivo de deuda de un departamento: ADMIN del edificio o residente de la unidad. */
@RestController
@RequestMapping("/api/v1/payments/debt-reasons")
public class DebtReasonController {
    private final DebtReasonService service;

    public DebtReasonController(DebtReasonService service) { this.service = service; }

    /** Motivo vigente, o 204 si no hay. */
    @GetMapping("/units/{unitId:[0-9]+}")
    public ResponseEntity<DebtReasonView> current(@PathVariable Long unitId) {
        return service.current(unitId).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** Crea o actualiza el motivo vigente (source = ADMIN o RESIDENT segun quien lo registra). */
    @PutMapping("/units/{unitId:[0-9]+}")
    public DebtReasonView save(@PathVariable Long unitId, @Valid @RequestBody DebtReasonRequest r) {
        return service.save(unitId, r);
    }

    /** Historial de motivos (solo ADMIN). */
    @GetMapping("/units/{unitId:[0-9]+}/history")
    public List<DebtReasonView> history(@PathVariable Long unitId) {
        return service.history(unitId);
    }
}
