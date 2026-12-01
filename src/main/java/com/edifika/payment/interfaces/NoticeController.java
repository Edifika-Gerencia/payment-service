package com.edifika.payment.interfaces;

import com.edifika.payment.application.NoticeService;
import com.edifika.payment.domain.PaymentNotice;
import com.edifika.payment.interfaces.Dtos.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/payments/notices")
public class NoticeController {
    private final NoticeService service;
    public NoticeController(NoticeService service) { this.service = service; }

    /** Cualquier residente (propietario o inquilino) avisa su pago de un cobro de su departamento. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentNotice submit(@Valid @RequestBody NoticeRequest r) { return service.submit(r); }

    @GetMapping
    public List<PaymentNotice> list(@RequestParam(required = false) Long buildingId, @RequestParam(required = false) String status) {
        return service.list(buildingId, status);
    }

    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasRole('ADMIN')")
    public PaymentNotice confirm(@PathVariable Long id, @RequestBody(required = false) NoticeDecision d) {
        return service.confirm(id, d == null ? null : d.note(), d == null ? null : d.movementId());
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasRole('ADMIN')")
    public PaymentNotice reject(@PathVariable Long id, @RequestBody NoticeDecision d) { return service.reject(id, d.note()); }
}
