package com.edifika.payment.application;

import com.edifika.payment.domain.*;
import com.edifika.payment.infrastructure.*;
import com.edifika.payment.interfaces.Dtos.*;
import com.edifika.payment.shared.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.temporal.ChronoUnit;
import java.util.*;

/** Conciliacion bancaria: empareja abonos del banco con pagos registrados (mismo monto y referencia/fecha cercana). */
@Service
@Transactional
public class BankService {

    private final BankMovementRepository movements;
    private final PaymentRepository payments;
    private final PaymentService paymentService;
    private final com.edifika.payment.shared.security.Access access;

    public BankService(BankMovementRepository movements, PaymentRepository payments, PaymentService paymentService,
                       com.edifika.payment.shared.security.Access access) {
        this.access = access;
        this.movements = movements;
        this.payments = payments;
        this.paymentService = paymentService;
    }

    /**
     * Para un abono que no tiene pago registrado: crea el pago con los datos del abono (monto, fecha, referencia),
     * actualiza el saldo de la cuota, emite el recibo y deja el abono conciliado, todo en una transaccion.
     */
    public BankMovement registerPayment(Long movementId, Long feeId, String method) {
        var m = own(movementId);
        if (!"UNMATCHED".equals(m.getStatus())) throw new BusinessException("El movimiento ya esta conciliado");
        String reference = m.getReference() != null ? m.getReference() : "BANCO-" + m.getId();
        var payment = paymentService.register(new PaymentRequest(feeId, m.getAmount(), method == null ? "TRANSFER" : method,
                reference, m.getMovementDate(), "Registrado desde conciliacion bancaria: " + m.getDescription()));
        if (!payment.getBuildingId().equals(m.getBuildingId()))
            throw new BusinessException("La cuota y el abono son de edificios distintos");
        link(m, payment);
        return m;
    }

    public BankMovement create(MovementRequest r) {
        access.assertBuilding(r.buildingId());
        return save(r.buildingId(), new MovementLine(r.movementDate(), r.description(), r.reference(), r.amount()));
    }

    public Map<String, Object> importLines(ImportMovementsRequest r) {
        access.assertBuilding(r.buildingId());
        int created = 0, duplicated = 0;
        for (var line : r.lines()) {
            try { save(r.buildingId(), line); created++; } catch (BusinessException e) { duplicated++; }
        }
        return Map.of("created", created, "duplicated", duplicated);
    }

    private BankMovement save(Long buildingId, MovementLine l) {
        String ref = l.reference() == null || l.reference().isBlank() ? null : l.reference().trim();
        if (ref != null && movements.existsByBuildingIdAndMovementDateAndAmountAndReference(buildingId, l.movementDate(), l.amount(), ref))
            throw BusinessException.conflict("El movimiento ya fue importado");
        var m = new BankMovement();
        m.setBuildingId(buildingId);
        m.setMovementDate(l.movementDate());
        m.setDescription(l.description().trim());
        m.setReference(ref);
        m.setAmount(l.amount());
        return movements.save(m);
    }

    @Transactional(readOnly = true)
    public List<BankMovement> list(Long buildingId) {
        if (buildingId != null) { access.assertBuilding(buildingId); return movements.findByBuildingIdOrderByMovementDateDesc(buildingId); }
        var mine = access.myBuildingIds();
        return movements.findAllByOrderByMovementDateDesc().stream().filter(m -> mine.contains(m.getBuildingId())).toList();
    }

    /** Conciliacion automatica de un edificio. */
    public ReconcileResult reconcile(Long buildingId) {
        access.assertBuilding(buildingId);
        var pool = new ArrayList<>(payments.findReconcilable(buildingId));
        int matched = 0;
        for (var m : movements.findByBuildingIdOrderByMovementDateDesc(buildingId)) {
            if (!"UNMATCHED".equals(m.getStatus())) continue;
            // 1) misma referencia y monto
            Payment hit = null;
            if (m.getReference() != null)
                hit = pool.stream().filter(p -> p.getAmount().compareTo(m.getAmount()) == 0 && p.getReference() != null
                        && p.getReference().equalsIgnoreCase(m.getReference())).findFirst().orElse(null);
            // 2) mismo monto y fecha a +-3 dias, solo si el candidato es unico
            if (hit == null) {
                var cands = pool.stream().filter(p -> p.getAmount().compareTo(m.getAmount()) == 0
                        && Math.abs(ChronoUnit.DAYS.between(p.getPaymentDate(), m.getMovementDate())) <= 3).toList();
                if (cands.size() == 1) hit = cands.get(0);
            }
            if (hit != null) { link(m, hit); pool.remove(hit); matched++; }
        }
        long pendingMov = movements.findByBuildingIdOrderByMovementDateDesc(buildingId).stream().filter(x -> "UNMATCHED".equals(x.getStatus())).count();
        return new ReconcileResult(matched, (int) pendingMov, pool.size());
    }

    public BankMovement match(Long movementId, Long paymentId) {
        var m = own(movementId);
        var p = payments.findById(paymentId).orElseThrow(() -> BusinessException.notFound("Pago no encontrado"));
        if (!"UNMATCHED".equals(m.getStatus())) throw new BusinessException("El movimiento ya esta conciliado");
        if (!"REGISTERED".equals(p.getStatus())) throw new BusinessException("El pago esta anulado");
        if (PaymentService.CULQI.equals(p.getMethod()))
            throw new BusinessException("Los pagos con tarjeta (Culqi) se concilian con su liquidacion, no uno a uno");
        if (p.isReconciled()) throw new BusinessException("El pago ya esta conciliado");
        if (!m.getBuildingId().equals(p.getBuildingId())) throw new BusinessException("El pago y el movimiento son de edificios distintos");
        if (m.getAmount().compareTo(p.getAmount()) != 0)
            throw new BusinessException("Los montos no coinciden (banco " + m.getAmount() + " vs pago " + p.getAmount() + ")");
        link(m, p);
        return m;
    }

    public BankMovement unmatch(Long movementId) {
        var m = own(movementId);
        if (m.getSettlementId() != null)
            throw new BusinessException("Este abono esta conciliado con una liquidacion de Culqi y no se puede desconciliar");
        if (m.getPaymentId() != null) payments.findById(m.getPaymentId()).ifPresent(p -> { p.setReconciled(false); payments.save(p); });
        m.setStatus("UNMATCHED");
        m.setPaymentId(null);
        return movements.save(m);
    }

    /** Si el banco ya tiene el abono (mismo monto y referencia = numero de operacion), lo deja conciliado. */
    public boolean tryLinkByReference(Payment p) {
        if (p.getReference() == null || PaymentService.CULQI.equals(p.getMethod())) return false;
        return movements.findByBuildingIdOrderByMovementDateDesc(p.getBuildingId()).stream()
                .filter(m -> "UNMATCHED".equals(m.getStatus()) && m.getReference() != null
                        && m.getReference().equalsIgnoreCase(p.getReference()) && m.getAmount().compareTo(p.getAmount()) == 0)
                .findFirst().map(m -> { link(m, p); return true; }).orElse(false);
    }

    private BankMovement own(Long id) {
        var m = movements.findById(id).orElseThrow(() -> BusinessException.notFound("Movimiento no encontrado"));
        access.assertBuilding(m.getBuildingId());
        return m;
    }

    private void link(BankMovement m, Payment p) {
        m.setStatus("MATCHED");
        m.setPaymentId(p.getId());
        p.setReconciled(true);
        movements.save(m);
        payments.save(p);
    }

    public void delete(Long id) {
        var m = own(id);
        if ("MATCHED".equals(m.getStatus())) throw new BusinessException("Desconcilia el movimiento antes de eliminarlo");
        movements.delete(m);
    }
}
