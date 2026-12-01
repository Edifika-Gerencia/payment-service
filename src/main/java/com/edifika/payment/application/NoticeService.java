package com.edifika.payment.application;

import com.edifika.payment.domain.PaymentNotice;
import com.edifika.payment.infrastructure.FeeRepository;
import com.edifika.payment.infrastructure.PaymentNoticeRepository;
import com.edifika.payment.interfaces.Dtos.NoticeRequest;
import com.edifika.payment.interfaces.Dtos.PaymentRequest;
import com.edifika.payment.shared.client.NotificationClient;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import com.edifika.payment.shared.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * El residente avisa que pago por transferencia/deposito (con su numero de operacion). El aviso NO modifica el cobro:
 * solo cuando el administrador lo confirma se registra el pago, se emite el recibo y se concilia con el banco.
 */
@Service
@Transactional
public class NoticeService {
    private final PaymentNoticeRepository notices;
    private final FeeRepository fees;
    private final PaymentService payments;
    private final BankService bank;
    private final Access access;
    private final NotificationClient notifier;

    public NoticeService(PaymentNoticeRepository notices, FeeRepository fees, PaymentService payments, BankService bank,
                         Access access, NotificationClient notifier) {
        this.notices = notices; this.fees = fees; this.payments = payments; this.bank = bank; this.access = access; this.notifier = notifier;
    }

    public PaymentNotice submit(NoticeRequest r) {
        var fee = fees.findById(r.feeId()).orElseThrow(() -> BusinessException.notFound("Cobro no encontrado"));
        access.assertUnit(fee.getUnitId());
        if ("CANCELLED".equals(fee.getStatus())) throw new BusinessException("El cobro esta anulado");
        if ("PAID".equals(fee.getStatus())) throw new BusinessException("El cobro ya esta pagado");
        if (r.amount().compareTo(fee.getBalance()) > 0)
            throw new BusinessException("El monto supera el saldo pendiente (" + fee.getBalance() + ")");
        if (r.paidDate().isAfter(LocalDate.now())) throw new BusinessException("La fecha de pago no puede ser futura");
        if (notices.existsByFeeIdAndOperationNumberIgnoreCaseAndStatusIn(fee.getId(), r.operationNumber().trim(), List.of("PENDING", "CONFIRMED")))
            throw BusinessException.conflict("Ya enviaste un aviso con ese numero de operacion para este cobro");
        var n = new PaymentNotice();
        n.setBuildingId(fee.getBuildingId()); n.setUnitId(fee.getUnitId()); n.setFeeId(fee.getId());
        n.setAmount(r.amount()); n.setMethod(r.method()); n.setOperationNumber(r.operationNumber().trim());
        n.setPaidDate(r.paidDate()); n.setNote(r.note()); n.setSubmittedBy(CurrentUser.id());
        return notices.save(n);
    }

    @Transactional(readOnly = true)
    public List<PaymentNotice> list(Long buildingId, String status) {
        var mine = access.myUnitIds();
        List<PaymentNotice> base = mine.isEmpty() ? List.of() : notices.findByUnitIdInOrderBySubmittedAtDesc(mine);
        if (buildingId != null) base = base.stream().filter(n -> n.getBuildingId().equals(buildingId)).toList();
        return base.stream().filter(n -> status == null || status.isBlank() || n.getStatus().equals(status)).toList();
    }

    /** Administrador: confirma el aviso -> registra el pago (saldo y recibo) y lo concilia con el banco si el abono existe. */
    public PaymentNotice confirm(Long id, String note, Long movementId) {
        var n = notices.findForUpdate(id).orElseThrow(() -> BusinessException.notFound("Aviso no encontrado"));
        access.assertBuilding(n.getBuildingId());
        if (!"PENDING".equals(n.getStatus())) throw new BusinessException("El aviso ya fue revisado");
        var p = payments.register(new PaymentRequest(n.getFeeId(), n.getAmount(), n.getMethod(), n.getOperationNumber(), n.getPaidDate(),
                "Aviso de pago #" + n.getId() + (n.getNote() == null ? "" : ": " + n.getNote())));
        boolean rec;
        if (movementId != null) { bank.match(movementId, p.getId()); rec = true; }
        else rec = bank.tryLinkByReference(p);
        n.setStatus("CONFIRMED"); n.setPaymentId(p.getId()); n.setReconciled(rec);
        review(n, note);
        notifier.notifyUser(n.getSubmittedBy(), "Pago confirmado", "Se confirmo tu pago de " + n.getAmount() + " (operacion " + n.getOperationNumber() + ").");
        return notices.save(n);
    }

    public PaymentNotice reject(Long id, String note) {
        var n = notices.findForUpdate(id).orElseThrow(() -> BusinessException.notFound("Aviso no encontrado"));
        access.assertBuilding(n.getBuildingId());
        if (!"PENDING".equals(n.getStatus())) throw new BusinessException("El aviso ya fue revisado");
        if (note == null || note.isBlank()) throw new BusinessException("Indica el motivo del rechazo");
        n.setStatus("REJECTED");
        review(n, note);
        notifier.notifyUser(n.getSubmittedBy(), "Pago no confirmado", "No se pudo confirmar tu aviso de pago (operacion " + n.getOperationNumber() + "): " + note);
        return notices.save(n);
    }

    private void review(PaymentNotice n, String note) {
        n.setReviewedBy(CurrentUser.id()); n.setReviewedAt(LocalDateTime.now()); n.setReviewNote(note);
    }
}
