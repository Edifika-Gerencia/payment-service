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
@RequestMapping("/api/v1/payments")
public class FinanceController {

    private final FeeService feeService;
    private final PaymentService paymentService;
    private final SummaryService summaryService;

    public FinanceController(FeeService feeService, PaymentService paymentService, SummaryService summaryService) {
        this.feeService = feeService;
        this.paymentService = paymentService;
        this.summaryService = summaryService;
    }

    // ---------- Cuotas ----------
    @PostMapping("/fees/generate")
    @PreAuthorize("hasRole('ADMIN')")
    public GenerateFeesResult generate(@Valid @RequestBody GenerateFeesRequest r) {
        return feeService.generate(r);
    }

    @GetMapping("/fees")
    public List<FeeView> fees(@RequestParam(required = false) Long buildingId, @RequestParam(required = false) Long unitId,
                              @RequestParam(required = false) String period, @RequestParam(required = false) String status) {
        return feeService.list(buildingId, unitId, period, status);
    }

    @GetMapping("/fees/{id}")
    public FeeView fee(@PathVariable Long id) { return feeService.get(id); }

    @PutMapping("/fees/{id}/cancel")
    @PreAuthorize("hasRole('ADMIN')")
    public FeeView cancelFee(@PathVariable Long id) { return feeService.view(feeService.cancel(id)); }

    // ---------- Pagos ----------
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentView register(@Valid @RequestBody PaymentRequest r) {
        var p = paymentService.register(r);
        return paymentService.get(p.getId());
    }

    @GetMapping
    public List<PaymentView> payments(@RequestParam(required = false) Long buildingId, @RequestParam(required = false) Long unitId,
                                      @RequestParam(required = false) Long feeId) {
        return paymentService.list(buildingId, unitId, feeId);
    }

    @GetMapping("/{id:\\d+}")
    public PaymentView payment(@PathVariable Long id) { return paymentService.get(id); }

    @PutMapping("/{id:\\d+}/void")
    @PreAuthorize("hasRole('ADMIN')")
    public PaymentView voidPayment(@PathVariable Long id, @Valid @RequestBody VoidRequest r) {
        paymentService.voidPayment(id, r.reason());
        return paymentService.get(id);
    }

    // ---------- Recibos ----------
    @GetMapping("/receipts")
    public List<ReceiptView> receipts(@RequestParam(required = false) Long buildingId) { return paymentService.listReceipts(buildingId); }

    @GetMapping("/receipts/{id}")
    public ReceiptView receipt(@PathVariable Long id) { return paymentService.getReceipt(id); }

    // ---------- Resumenes ----------
    @GetMapping("/summary")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> summary(@RequestParam Long buildingId, @RequestParam(required = false) String from,
                                       @RequestParam(required = false) String to) {
        return summaryService.building(buildingId, from, to);
    }

    @GetMapping("/overview")
    @PreAuthorize("hasRole('SUPERADMIN')")
    public java.util.Collection<Map<String, Object>> overview() { return summaryService.overview(); }

    /** Deuda vigente de la unidad (misma regla que bloquea reservas). Residente de la unidad o ADMIN del edificio. */
    @GetMapping("/debt-status/units/{unitId:[0-9]+}")
    public FeeService.DebtStatus debtStatus(@PathVariable Long unitId) {
        return feeService.debtStatusFor(unitId);
    }

    @GetMapping("/summary/me")
    public Map<String, Object> mySummary() { return summaryService.mine(); }
}
