package com.edifika.payment.application;

import com.edifika.payment.domain.*;
import com.edifika.payment.infrastructure.*;
import com.edifika.payment.interfaces.Dtos.*;
import com.edifika.payment.online.domain.exceptions.PaymentAlreadyInProgressException;
import com.edifika.payment.online.domain.model.valueobjects.DepositAccountSnapshot;
import com.edifika.payment.online.domain.model.valueobjects.OnlinePaymentStatus;
import com.edifika.payment.online.infrastructure.persistence.jpa.repositories.OnlinePaymentAttemptRepository;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import com.edifika.payment.shared.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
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
    private final OnlinePaymentAttemptRepository onlineAttempts;

    public static final String CULQI = "CULQI";

    /** Opcional (setter): cierra el motivo de deuda vigente cuando la unidad queda al dia. */
    private DebtReasonService debtReasons;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setDebtReasons(DebtReasonService debtReasons) { this.debtReasons = debtReasons; }

    public PaymentService(FeeRepository fees, PaymentRepository payments, ReceiptRepository receipts,
                          BankMovementRepository bank, Access access, OnlinePaymentAttemptRepository onlineAttempts) {
        this.onlineAttempts = onlineAttempts;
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
        // bloqueo contra pago doble: hay un cobro con tarjeta en curso o en verificacion para esta cuota
        if (onlineAttempts.existsByFeeIdAndStatusIn(fee.getId(), OnlinePaymentStatus.activeStatuses()))
            throw new PaymentAlreadyInProgressException();
        if (r.amount().compareTo(fee.getBalance()) > 0)
            throw new BusinessException("El monto (" + r.amount() + ") supera el saldo pendiente (" + fee.getBalance() + ")");
        var date = r.paymentDate() == null ? LocalDate.now() : r.paymentDate();
        if (date.isAfter(LocalDate.now())) throw new BusinessException("La fecha de pago no puede ser futura");
        if (!"CASH".equals(r.method()) && (r.reference() == null || r.reference().isBlank()))
            throw new BusinessException("Indica el numero de operacion o referencia del pago");
        return applyPayment(fee, new PaymentData(r.amount(), r.method(), r.reference() == null ? null : r.reference().trim(),
                date, r.notes(), CurrentUser.id(), null, null, null));
    }

    /** Datos de un pago ya validado. Los campos de tarjeta y cuenta de deposito solo vienen en pagos en linea. */
    public record PaymentData(BigDecimal amount, String method, String reference, LocalDate paymentDate, String notes,
                              Long registeredBy, String cardLastFour, String cardBrand, DepositAccountSnapshot deposit) {}

    /**
     * Crea el pago REGISTERED, lo suma a la cuota y emite el recibo. La cuota debe venir bloqueada (findForUpdate)
     * y las reglas de acceso ya validadas. La usan el registro manual y la aprobacion de pagos en linea.
     */
    public Payment applyPayment(Fee fee, PaymentData d) {
        if ("CANCELLED".equals(fee.getStatus())) throw new BusinessException("La cuota esta anulada");
        if ("PAID".equals(fee.getStatus())) throw new BusinessException("La cuota ya esta pagada");
        if (d.amount().signum() <= 0 || d.amount().compareTo(fee.getBalance()) > 0)
            throw new BusinessException("El monto (" + d.amount() + ") supera el saldo pendiente (" + fee.getBalance() + ")");
        var p = new Payment();
        p.setFeeId(fee.getId());
        p.setBuildingId(fee.getBuildingId());
        p.setUnitId(fee.getUnitId());
        p.setRegisteredBy(d.registeredBy());
        p.setAmount(d.amount());
        p.setMethod(d.method());
        p.setReference(d.reference());
        p.setPaymentDate(d.paymentDate());
        p.setNotes(d.notes());
        p.setCardLastFour(d.cardLastFour());
        p.setCardBrand(d.cardBrand());
        if (d.deposit() != null) {
            p.setDepositBankName(d.deposit().bankName());
            p.setDepositAccountHolder(d.deposit().accountHolder());
            p.setDepositAccountMasked(d.deposit().accountNumberMasked());
        }
        p = payments.save(p);

        fee.setPaidAmount(fee.getPaidAmount().add(d.amount()));
        fee.recalculateStatus();
        fees.save(fee);
        if (debtReasons != null) debtReasons.closeIfSettled(fee.getUnitId());

        var rc = new Receipt();
        rc.setPaymentId(p.getId());
        rc.setFeeId(fee.getId());
        rc.setBuildingId(fee.getBuildingId());
        rc.setUnitId(fee.getUnitId());
        rc.setPeriod(fee.getPeriod());
        rc.setConcept(fee.getDescription());
        rc.setAmount(d.amount());
        rc.setBalanceAfter(fee.getBalance());
        rc.setMethod(d.method());
        rc.setDepositBankName(p.getDepositBankName());
        rc.setDepositAccountHolder(p.getDepositAccountHolder());
        rc.setDepositAccountMasked(p.getDepositAccountMasked());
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
        if (CULQI.equals(p.getMethod()))
            throw BusinessException.conflict("Los pagos con tarjeta se devuelven con un reembolso, no se anulan");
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
                p.isReconciled(), p.getNotes(), p.getVoidReason(), p.getCreatedAt(), p.getCardLastFour(), p.getCardBrand(),
                p.getDepositBankName(), p.getDepositAccountHolder(), p.getDepositAccountMasked(), p.getSettlementId());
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
                r.getPeriod(), r.getConcept(), r.getAmount(), r.getBalanceAfter(), r.getMethod(), r.getStatus(), r.getIssuedAt(),
                r.getDepositBankName(), r.getDepositAccountHolder(), r.getDepositAccountMasked());
    }
}
