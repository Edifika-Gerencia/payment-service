package com.edifika.payment.application;

import com.edifika.payment.domain.CulqiSettlement;
import com.edifika.payment.domain.Expense;
import com.edifika.payment.domain.Payment;
import com.edifika.payment.infrastructure.BankMovementRepository;
import com.edifika.payment.infrastructure.CulqiSettlementRepository;
import com.edifika.payment.infrastructure.ExpenseRepository;
import com.edifika.payment.infrastructure.PaymentRepository;
import com.edifika.payment.interfaces.Dtos.SettlementRequest;
import com.edifika.payment.interfaces.Dtos.SettlementView;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import com.edifika.payment.shared.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Liquidaciones de Culqi (simuladas): el ADMIN agrupa pagos CULQI aprobados de su edificio con los montos del reporte
 * de Culqi y luego las concilia con el abono neto de la cuenta referencial del edificio. Al conciliar se registra la
 * comision (con IGV) como gasto ADMINISTRATIVE del proveedor "Culqi".
 */
@Service
@Transactional
public class SettlementService {
    public static final String CULQI_SUPPLIER = "Culqi";

    private final CulqiSettlementRepository settlements;
    private final PaymentRepository payments;
    private final BankMovementRepository movements;
    private final ExpenseRepository expenses;
    private final Access access;

    public SettlementService(CulqiSettlementRepository settlements, PaymentRepository payments, BankMovementRepository movements,
                             ExpenseRepository expenses, Access access) {
        this.settlements = settlements;
        this.payments = payments;
        this.movements = movements;
        this.expenses = expenses;
        this.access = access;
    }

    public SettlementView create(SettlementRequest r) {
        access.assertBuilding(r.buildingId());
        if (r.settlementDate().isAfter(LocalDate.now())) throw new BusinessException("La fecha de la liquidacion no puede ser futura");
        var ids = new LinkedHashSet<>(r.paymentIds());
        if (ids.size() != r.paymentIds().size()) throw new BusinessException("Hay pagos repetidos en la liquidacion");
        List<Payment> list = payments.findForUpdateByIdIn(ids);
        if (list.size() != ids.size()) throw BusinessException.notFound("Algun pago de la liquidacion no existe");
        for (var p : list) {
            if (!p.getBuildingId().equals(r.buildingId()))
                throw BusinessException.conflict("El pago #" + p.getId() + " es de otro edificio");
            if (!PaymentService.CULQI.equals(p.getMethod()) || !"REGISTERED".equals(p.getStatus()))
                throw BusinessException.conflict("El pago #" + p.getId() + " no es un pago con tarjeta (Culqi) aprobado");
            if (p.getSettlementId() != null)
                throw BusinessException.conflict("El pago #" + p.getId() + " ya esta en la liquidacion #" + p.getSettlementId());
        }
        BigDecimal sum = list.stream().map(Payment::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (r.grossAmount().compareTo(sum) != 0)
            throw new BusinessException("El bruto (" + r.grossAmount() + ") no coincide con la suma de los pagos (" + sum + ")");
        BigDecimal expectedNet = r.grossAmount().subtract(r.commissionAmount()).subtract(r.igvAmount());
        if (r.netAmount().compareTo(expectedNet) != 0)
            throw new BusinessException("El neto (" + r.netAmount() + ") debe ser bruto - comision - IGV (" + expectedNet + ")");

        var s = new CulqiSettlement();
        s.setBuildingId(r.buildingId());
        s.setSettlementDate(r.settlementDate());
        s.setCulqiReference(r.culqiReference() == null || r.culqiReference().isBlank() ? null : r.culqiReference().trim());
        s.setGrossAmount(r.grossAmount());
        s.setCommissionAmount(r.commissionAmount());
        s.setIgvAmount(r.igvAmount());
        s.setNetAmount(r.netAmount());
        s.setPaymentCount(list.size());
        s.setCreatedBy(CurrentUser.id());
        s = settlements.save(s);
        for (var p : list) p.setSettlementId(s.getId());
        payments.saveAll(list);
        return view(s, list);
    }

    /** Concilia la liquidacion con el abono neto del banco: pagos conciliados + gasto por la comision. */
    public SettlementView match(Long settlementId, Long movementId) {
        var current = settlements.findById(settlementId).orElseThrow(() -> BusinessException.notFound("Liquidacion no encontrada"));
        access.assertBuilding(current.getBuildingId());
        var s = settlements.findForUpdate(settlementId).orElseThrow();
        if (!"PENDING".equals(s.getStatus())) throw BusinessException.conflict("La liquidacion ya esta conciliada");
        var m = movements.findById(movementId).orElseThrow(() -> BusinessException.notFound("Movimiento no encontrado"));
        if (!m.getBuildingId().equals(s.getBuildingId())) throw BusinessException.conflict("El abono es de otro edificio");
        if (!"UNMATCHED".equals(m.getStatus())) throw BusinessException.conflict("El movimiento ya esta conciliado");
        if (m.getAmount().compareTo(s.getNetAmount()) != 0)
            throw new BusinessException("Los montos no coinciden (banco " + m.getAmount() + " vs neto de la liquidacion " + s.getNetAmount() + ")");

        m.setStatus("MATCHED");
        m.setSettlementId(s.getId());
        m.setPaymentId(null);
        movements.save(m);
        var list = payments.findBySettlementId(s.getId());
        list.forEach(p -> p.setReconciled(true));
        payments.saveAll(list);

        BigDecimal fee = s.getCommissionAmount().add(s.getIgvAmount());
        if (fee.signum() > 0) {
            var e = new Expense();
            e.setBuildingId(s.getBuildingId());
            e.setCategory("ADMINISTRATIVE");
            e.setSupplier(CULQI_SUPPLIER);
            e.setDescription("Comisión Culqi – liquidación #" + s.getId() + (s.getCulqiReference() == null ? "" : " (" + s.getCulqiReference() + ")")
                    + " · comisión " + s.getCommissionAmount() + " + IGV " + s.getIgvAmount());
            e.setAmount(fee);
            e.setExpenseDate(m.getMovementDate().isAfter(LocalDate.now()) ? LocalDate.now() : m.getMovementDate());
            e.setCreatedBy(CurrentUser.id());
            s.setExpenseId(expenses.save(e).getId());
        }
        s.setStatus("MATCHED");
        s.setBankMovementId(m.getId());
        s.setMatchedAt(LocalDateTime.now());
        return view(settlements.save(s), list);
    }

    @Transactional(readOnly = true)
    public List<SettlementView> list(Long buildingId) {
        access.assertBuilding(buildingId);
        return settlements.findByBuildingIdOrderBySettlementDateDescIdDesc(buildingId).stream()
                .map(s -> view(s, payments.findBySettlementId(s.getId()))).toList();
    }

    private static SettlementView view(CulqiSettlement s, List<Payment> list) {
        return new SettlementView(s.getId(), s.getBuildingId(), s.getSettlementDate(), s.getCulqiReference(), s.getGrossAmount(),
                s.getCommissionAmount(), s.getIgvAmount(), s.getNetAmount(), s.getStatus(), s.getBankMovementId(), s.getExpenseId(),
                list.stream().map(Payment::getId).sorted().toList(), s.getCreatedAt(), s.getMatchedAt());
    }
}
