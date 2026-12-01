package com.edifika.payment.application;

import com.edifika.payment.domain.*;
import com.edifika.payment.infrastructure.*;
import com.edifika.payment.interfaces.Dtos.*;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import com.edifika.payment.shared.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
public class PaymentService {

    private final FeeRepository fees;
    private final PaymentRepository payments;
    private final ReceiptRepository receipts;
    private final BankMovementRepository bank;
    private final Access access;

    public PaymentService(FeeRepository fees, PaymentRepository payments, ReceiptRepository receipts,
                          BankMovementRepository bank, Access access) {
        this.fees = fees;
        this.payments = payments;
        this.receipts = receipts;
        this.bank = bank;
        this.access = access;
    }

    /** Registra un pago: valida el saldo, actualiza la cuota y emite el recibo en una sola transaccion. */
    public Payment register(PaymentRequest r) {
        var fee = fees.findForUpdate(r.feeId()).orElseThrow(() -> BusinessException.notFound("Cuota no encontrada"));
        access.assertUnit(fee.getUnitId());
        if ("CANCELLED".equals(fee.getStatus())) throw new BusinessException("La cuota esta anulada");
        if ("PAID".equals(fee.getStatus())) throw new BusinessException("La cuota ya esta pagada");
        if (r.amount().compareTo(fee.getBalance()) > 0)
            throw new BusinessException("El monto (" + r.amount() + ") supera el saldo pendiente (" + fee.getBalance() + ")");
        var date = r.paymentDate() == null ? LocalDate.now() : r.paymentDate();
        if (date.isAfter(LocalDate.now())) throw new BusinessException("La fecha de pago no puede ser futura");
        if (!"CASH".equals(r.method()) && (r.reference() == null || r.reference().isBlank()))
            throw new BusinessException("Indica el numero de operacion o referencia del pago");

        var p = new Payment();
        p.setFeeId(fee.getId());
        p.setBuildingId(fee.getBuildingId());
        p.setUnitId(fee.getUnitId());
        p.setRegisteredBy(CurrentUser.id());
        p.setAmount(r.amount());
        p.setMethod(r.method());
        p.setReference(r.reference() == null ? null : r.reference().trim());
        p.setPaymentDate(date);
        p.setNotes(r.notes());
        p = payments.save(p);

        fee.setPaidAmount(fee.getPaidAmount().add(r.amount()));
        fee.recalculateStatus();
        fees.save(fee);

        var rc = new Receipt();
        rc.setPaymentId(p.getId());
        rc.setFeeId(fee.getId());
        rc.setBuildingId(fee.getBuildingId());
        rc.setUnitId(fee.getUnitId());
        rc.setPeriod(fee.getPeriod());
        rc.setConcept(fee.getDescription());
        rc.setAmount(r.amount());
        rc.setBalanceAfter(fee.getBalance());
        rc.setMethod(r.method());
        rc = receipts.save(rc);
        rc.setNumber(String.format("REC-%d-%06d", LocalDate.now().getYear(), rc.getId()));
        receipts.save(rc);
        p.setReceiptId(rc.getId());
        return payments.save(p);
    }

    /** Anula un pago: devuelve el saldo a la cuota, anula el recibo y libera la conciliacion. */
    public Payment voidPayment(Long id, String reason) {
        var p = payments.findById(id).orElseThrow(() -> BusinessException.notFound("Pago no encontrado"));
        access.assertBuilding(p.getBuildingId());
        if ("VOIDED".equals(p.getStatus())) throw new BusinessException("El pago ya esta anulado");
        var fee = fees.findForUpdate(p.getFeeId()).orElseThrow();
        fee.setPaidAmount(fee.getPaidAmount().subtract(p.getAmount()).max(java.math.BigDecimal.ZERO));
        fee.recalculateStatus();
        fees.save(fee);
        p.setStatus("VOIDED");
        p.setVoidReason(reason);
        p.setVoidedAt(java.time.LocalDateTime.now());
        if (p.isReconciled()) {
            bank.findByPaymentId(p.getId()).ifPresent(m -> { m.setStatus("UNMATCHED"); m.setPaymentId(null); bank.save(m); });
            p.setReconciled(false);
        }
        receipts.findByPaymentId(p.getId()).ifPresent(rc -> { rc.setStatus("VOIDED"); receipts.save(rc); });
        return payments.save(p);
    }

    @Transactional(readOnly = true)
    public List<PaymentView> list(Long buildingId, Long unitId, Long feeId) {
        List<Payment> base;
        var mine = access.myUnitIds();
        base = mine.isEmpty() ? List.of() : payments.findByUnitIdIn(mine);
        if (feeId != null) base = base.stream().filter(p -> p.getFeeId().equals(feeId)).toList();
        if (buildingId != null) base = base.stream().filter(p -> p.getBuildingId().equals(buildingId)).toList();
        var numbers = receipts.findAllById(base.stream().map(Payment::getReceiptId).filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Receipt::getId, Receipt::getNumber));
        return base.stream()
                .filter(p -> unitId == null || p.getUnitId().equals(unitId))
                .sorted(Comparator.comparing(Payment::getPaymentDate).reversed().thenComparing(Payment::getId, Comparator.reverseOrder()))
                .map(p -> view(p, numbers.get(p.getReceiptId()))).toList();
    }

    @Transactional(readOnly = true)
    public PaymentView get(Long id) {
        var p = payments.findById(id).orElseThrow(() -> BusinessException.notFound("Pago no encontrado"));
        access.assertUnit(p.getUnitId());
        return view(p, p.getReceiptId() == null ? null : receipts.findById(p.getReceiptId()).map(Receipt::getNumber).orElse(null));
    }

    public PaymentView view(Payment p, String receiptNumber) {
        return new PaymentView(p.getId(), p.getFeeId(), p.getBuildingId(), p.getUnitId(), p.getRegisteredBy(), p.getAmount(),
                p.getMethod(), p.getReference(), p.getPaymentDate(), p.getStatus(), p.getReceiptId(), receiptNumber,
                p.isReconciled(), p.getNotes(), p.getVoidReason(), p.getCreatedAt());
    }

    // ----- Recibos -----
    @Transactional(readOnly = true)
    public List<ReceiptView> listReceipts(Long buildingId) {
        List<Receipt> base;
        var mine = access.myUnitIds();
        base = mine.isEmpty() ? List.of() : receipts.findByUnitIdInOrderByIdDesc(mine);
        if (buildingId != null) base = base.stream().filter(r -> r.getBuildingId().equals(buildingId)).toList();
        return base.stream().map(this::receiptView).toList();
    }

    @Transactional(readOnly = true)
    public ReceiptView getReceipt(Long id) {
        var rc = receipts.findById(id).orElseThrow(() -> BusinessException.notFound("Recibo no encontrado"));
        access.assertUnit(rc.getUnitId());
        return receiptView(rc);
    }

    private ReceiptView receiptView(Receipt r) {
        return new ReceiptView(r.getId(), r.getNumber(), r.getPaymentId(), r.getFeeId(), r.getBuildingId(), r.getUnitId(),
                r.getPeriod(), r.getConcept(), r.getAmount(), r.getBalanceAfter(), r.getMethod(), r.getStatus(), r.getIssuedAt());
    }
}
