package com.edifika.payment.interfaces;

import com.edifika.payment.application.*;
import com.edifika.payment.domain.*;
import com.edifika.payment.interfaces.Dtos.*;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/v1/payments/bank")
@PreAuthorize("hasRole('ADMIN')")
public class BankController {
    private final BankService service;
    public BankController(BankService service) { this.service = service; }

    @GetMapping("/movements")
    public List<BankMovement> list(@RequestParam(required = false) Long buildingId) { return service.list(buildingId); }

    @PostMapping("/movements")
    @ResponseStatus(HttpStatus.CREATED)
    public BankMovement create(@Valid @RequestBody MovementRequest r) { return service.create(r); }

    @PostMapping("/movements/import")
    public Map<String, Object> importLines(@Valid @RequestBody ImportMovementsRequest r) { return service.importLines(r); }

    @PostMapping("/reconcile")
    public ReconcileResult reconcile(@RequestParam Long buildingId) { return service.reconcile(buildingId); }

    @PutMapping("/movements/{id}/match")
    public BankMovement match(@PathVariable Long id, @Valid @RequestBody MatchRequest r) { return service.match(id, r.paymentId()); }

    @PostMapping("/movements/{id}/register-payment")
    public BankMovement registerPayment(@PathVariable Long id, @Valid @RequestBody RegisterFromMovementRequest r) {
        return service.registerPayment(id, r.feeId(), r.method());
    }

    @PutMapping("/movements/{id}/unmatch")
    public BankMovement unmatch(@PathVariable Long id) { return service.unmatch(id); }

    @DeleteMapping("/movements/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) { service.delete(id); }
}
