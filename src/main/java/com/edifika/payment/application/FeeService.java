package com.edifika.payment.application;

import com.edifika.payment.domain.Fee;
import com.edifika.payment.infrastructure.FeeRepository;
import com.edifika.payment.interfaces.Dtos.*;
import com.edifika.payment.shared.client.NotificationClient;
import com.edifika.payment.shared.client.ResidentialClient;
import com.edifika.payment.online.domain.exceptions.PaymentAlreadyInProgressException;
import com.edifika.payment.online.domain.model.valueobjects.OnlinePaymentStatus;
import com.edifika.payment.online.infrastructure.persistence.jpa.repositories.OnlinePaymentAttemptRepository;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import com.edifika.payment.shared.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
public class FeeService {

    private final FeeRepository fees;
    private final ResidentialClient residential;
    private final Access access;
    private final NotificationClient notifier;
    private final OnlinePaymentAttemptRepository onlineAttempts;

    public FeeService(FeeRepository fees, ResidentialClient residential, Access access, NotificationClient notifier,
                      OnlinePaymentAttemptRepository onlineAttempts) {
        this.onlineAttempts = onlineAttempts;
        this.fees = fees;
        this.residential = residential;
        this.access = access;
        this.notifier = notifier;
    }

    /** Genera una cuota por departamento y periodo. Nunca duplica (departamento, periodo, tipo). */
    public GenerateFeesResult generate(GenerateFeesRequest r) {
        access.assertBuilding(r.buildingId());
        var units = residential.unitsByBuilding(r.buildingId()).stream()
                .filter(u -> !"INACTIVE".equals(u.status())).toList();
        if (units.isEmpty()) throw new BusinessException("El edificio no tiene departamentos activos");
        if ("PARTICIPATION".equals(r.mode())) {
            double total = units.stream().mapToDouble(u -> u.participationPercentage() == null ? 0 : u.participationPercentage()).sum();
            if (total <= 0) throw new BusinessException("Los departamentos no tienen porcentaje de participacion definido");
        }
        int created = 0;
        BigDecimal totalBilled = BigDecimal.ZERO;
        List<Long> skipped = new ArrayList<>();
        List<Long> chargedUnits = new ArrayList<>();
        for (var u : units) {
            if (fees.existsByUnitIdAndPeriodAndType(u.idUnit(), r.period(), r.type())) {
                skipped.add(u.idUnit());
                continue;
            }
            BigDecimal amount = "FIXED".equals(r.mode()) ? r.amount()
                    : r.amount().multiply(BigDecimal.valueOf(u.participationPercentage() == null ? 0 : u.participationPercentage()))
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            if (amount.signum() <= 0) { skipped.add(u.idUnit()); continue; }
            var f = new Fee();
            f.setBuildingId(r.buildingId());
            f.setUnitId(u.idUnit());
            f.setPeriod(r.period());
            f.setType(r.type());
            f.setDescription(r.description() == null || r.description().isBlank() ? defaultDescription(r.type(), r.period()) : r.description().trim());
            f.setAmount(amount.setScale(2, RoundingMode.HALF_UP));
            f.setDueDate(r.dueDate());
            fees.save(f);
            created++;
            totalBilled = totalBilled.add(f.getAmount());
            chargedUnits.add(u.idUnit());
        }
        if (created > 0) notifyResidents(r.buildingId(), chargedUnits, r.period());
        return new GenerateFeesResult(created, skipped.size(), totalBilled, skipped);
    }

    private void notifyResidents(Long buildingId, List<Long> unitIds, String period) {
        try {
            residential.residentsByBuilding(buildingId).stream()
                    .filter(r -> "ACTIVE".equals(r.status()) && unitIds.contains(r.idUnit()))
                    .map(ResidentialClient.UserUnit::idUser).distinct()
                    .forEach(uid -> notifier.notifyUser(uid, "Nueva cuota " + period,
                            "Se genero tu cuota del periodo " + period + ". Revisa el detalle y la fecha de vencimiento en Cuotas."));
        } catch (Exception ignored) { /* notificar es opcional */ }
    }

    static String defaultDescription(String type, String period) {
        return switch (type) {
            case "MAINTENANCE" -> "Cuota de mantenimiento " + period;
            case "EXTRAORDINARY" -> "Cuota extraordinaria " + period;
            case "WATER" -> "Consumo de agua " + period;
            default -> "Cargo " + period;
        };
    }

    /** Cobro de una reserva (lo crea el servicio Reservation). Idempotente por reserva. */
    public Fee createReservationFee(Long reservationId, Long buildingId, Long unitId, java.math.BigDecimal amount,
                                    LocalDate date, String description) {
        var existing = fees.findForUpdateByTypeAndReference("RESERVATION", reservationId);
        if (existing.isPresent()) return existing.get();
        var f = new Fee();
        f.setBuildingId(buildingId); f.setUnitId(unitId); f.setType("RESERVATION"); f.setReferenceId(reservationId);
        f.setPeriod(date.toString().substring(0, 7)); f.setDescription(description); f.setAmount(amount);
        f.setDueDate(date);
        return fees.save(f);
    }

    /**
     * La reserva se cancelo: el cobro desaparece (anulado). Si hay penalidad, el cobro pasa a ser solo la penalidad.
     * Si ya tenia pagos no se toca (requiere revision del administrador) y se devuelve false.
     */
    public boolean cancelReservationFee(Long reservationId, java.math.BigDecimal penalty, String description) {
        var f = fees.findForUpdateByTypeAndReference("RESERVATION", reservationId).orElse(null);
        if (f == null) return true;
        if (f.getPaidAmount().signum() > 0) return false;
        if (hasOnlinePaymentInProgress(f)) return false;   // un cobro con tarjeta en curso: lo revisa el administrador
        if (penalty != null && penalty.signum() > 0) {
            f.setAmount(penalty); f.setDescription(description); f.setStatus("PENDING");
        } else f.setStatus("CANCELLED");
        fees.save(f);
        return true;
    }

    /** ADMIN: crea una cuota para un departamento de su edificio. */
    public Fee createDebt(DebtRequest r) {
        access.assertBuilding(r.buildingId());
        boolean unitInBuilding = residential.unitsByBuilding(r.buildingId()).stream().anyMatch(u -> u.idUnit().equals(r.unitId()));
        if (!unitInBuilding) throw new BusinessException("El departamento no pertenece al edificio");
        var f = new Fee();
        f.setBuildingId(r.buildingId());
        f.setUnitId(r.unitId());
        f.setPeriod(r.period());
        f.setType(r.type());
        f.setDescription(r.description() == null || r.description().isBlank() ? defaultDescription(r.type(), r.period()) : r.description().trim());
        f.setAmount(r.amount().setScale(2, RoundingMode.HALF_UP));
        f.setDueDate(r.dueDate());
        return createSingle(f);
    }

    public Fee createSingle(Fee f) {
        if (fees.existsByUnitIdAndPeriodAndType(f.getUnitId(), f.getPeriod(), f.getType()))
            throw BusinessException.conflict("Ya existe una cuota " + f.getType() + " para ese departamento y periodo");
        return fees.save(f);
    }

    public Fee cancel(Long id) {
        var f = fees.findForUpdate(id).orElseThrow(() -> BusinessException.notFound("Cuota no encontrada"));
        access.assertBuilding(f.getBuildingId());
        if (f.getPaidAmount().signum() > 0) throw new BusinessException("No se puede anular una cuota con pagos. Anula primero los pagos");
        if (hasOnlinePaymentInProgress(f)) throw new PaymentAlreadyInProgressException();
        f.setStatus("CANCELLED");
        var saved = fees.save(f);
        if (debtReasons != null) debtReasons.closeIfSettled(saved.getUnitId());
        return saved;
    }

    public record DebtStatus(boolean hasDebt, BigDecimal overdueAmount, int overdueFeesCount) {}

    /**
     * Deuda vigente de un departamento: cuotas VENCIDAS (vencimiento antes de hoy) con saldo &gt; 0, en PENDING o PARTIAL,
     * INCLUIDAS las cuotas de reservas. Es la misma regla que marca "Vencida" en la tabla de saldos de la web.
     */
    @Transactional(readOnly = true)
    public DebtStatus debtStatus(Long unitId) {
        LocalDate today = LocalDate.now();
        var overdue = fees.findByUnitId(unitId).stream()
                .filter(f -> "PENDING".equals(f.getStatus()) || "PARTIAL".equals(f.getStatus()))
                .filter(f -> f.getDueDate().isBefore(today))
                .filter(f -> f.getBalance().signum() > 0)
                .toList();
        BigDecimal amount = overdue.stream().map(Fee::getBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new DebtStatus(!overdue.isEmpty(), amount, overdue.size());
    }

    /** Para la app: el residente de la unidad o el ADMIN de su edificio consultan si puede reservar. */
    @Transactional(readOnly = true)
    public DebtStatus debtStatusFor(Long unitId) {
        access.assertUnit(unitId);
        return debtStatus(unitId);
    }

    /** Opcional (setter) para no cambiar el constructor que usan los tests existentes. */
    private DebtReasonService debtReasons;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setDebtReasons(DebtReasonService debtReasons) { this.debtReasons = debtReasons; }

    private boolean hasOnlinePaymentInProgress(Fee f) {
        return onlineAttempts.existsByFeeIdAndStatusIn(f.getId(), OnlinePaymentStatus.activeStatuses());
    }

    @Transactional(readOnly = true)
    public List<FeeView> list(Long buildingId, Long unitId, String period, String status) {
        List<Fee> base;
        var mine = access.myUnitIds();
        if (unitId != null && !mine.contains(unitId)) throw BusinessException.forbidden("No tienes acceso a este departamento");
        base = unitId != null ? fees.findByUnitId(unitId) : mine.isEmpty() ? List.of() : fees.findByUnitIdIn(mine);
        var filtered = base.stream()
                .filter(f -> buildingId == null || f.getBuildingId().equals(buildingId))
                .filter(f -> period == null || period.isBlank() || f.getPeriod().equals(period))
                .toList();
        // motivo vigente de la deuda: solo en las cuotas con saldo pendiente
        var withBalance = filtered.stream().filter(DebtReasonService::isOpen).map(Fee::getUnitId).collect(java.util.stream.Collectors.toSet());
        var reasonByUnit = debtReasons == null ? java.util.Map.<Long, com.edifika.payment.interfaces.Dtos.DebtReasonSummary>of()
                : debtReasons.currentByUnit(withBalance);
        return filtered.stream()
                .map(f -> DebtReasonService.isOpen(f) && reasonByUnit.containsKey(f.getUnitId())
                        ? view(f).withDebtReason(reasonByUnit.get(f.getUnitId())) : view(f))
                .filter(v -> status == null || status.isBlank() || v.status().equals(status) || ("OVERDUE".equals(status) && v.overdue()))
                .sorted(Comparator.comparing(FeeView::period).reversed().thenComparing(FeeView::unitId))
                .toList();
    }

    @Transactional(readOnly = true)
    public FeeView get(Long id) {
        var f = fees.findById(id).orElseThrow(() -> BusinessException.notFound("Cuota no encontrada"));
        access.assertUnit(f.getUnitId());
        return view(f);
    }

    public FeeView view(Fee f) {
        boolean overdue = ("PENDING".equals(f.getStatus()) || "PARTIAL".equals(f.getStatus())) && f.getDueDate().isBefore(LocalDate.now());
        return new FeeView(f.getId(), f.getBuildingId(), f.getUnitId(), f.getPeriod(), f.getType(), f.getDescription(),
                f.getAmount(), f.getPaidAmount(), f.getBalance(), f.getDueDate(), f.getStatus(), overdue, null);
    }
}
