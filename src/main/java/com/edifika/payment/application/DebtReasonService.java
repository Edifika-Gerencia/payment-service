package com.edifika.payment.application;

import com.edifika.payment.domain.DebtReason;
import com.edifika.payment.domain.Fee;
import com.edifika.payment.infrastructure.DebtReasonRepository;
import com.edifika.payment.infrastructure.FeeRepository;
import com.edifika.payment.interfaces.Dtos.DebtReasonRequest;
import com.edifika.payment.interfaces.Dtos.DebtReasonSummary;
import com.edifika.payment.interfaces.Dtos.DebtReasonView;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import com.edifika.payment.shared.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Motivo de deuda por departamento. Permisos: ADMIN del edificio de la unidad o residente de la unidad
 * ({@link Access#assertUnit}); otra unidad u otro edificio: 403. Solo se registra si la unidad tiene deuda
 * (saldo pendiente &gt; 0, igual que la tabla "Residentes con saldos pendientes"); si no: 409.
 */
@Service
public class DebtReasonService {
    private final DebtReasonRepository reasons;
    private final FeeRepository fees;
    private final Access access;

    public DebtReasonService(DebtReasonRepository reasons, FeeRepository fees, Access access) {
        this.reasons = reasons;
        this.fees = fees;
        this.access = access;
    }

    /** Cuotas abiertas con saldo: lo que la web muestra como saldo pendiente. */
    static boolean isOpen(Fee f) {
        return ("PENDING".equals(f.getStatus()) || "PARTIAL".equals(f.getStatus())) && f.getBalance().signum() > 0;
    }

    private List<Fee> openFees(Long unitId) {
        return fees.findByUnitId(unitId).stream().filter(DebtReasonService::isOpen).toList();
    }

    /** Motivo vigente, o vacio si no hay o la unidad ya no tiene deuda (204). */
    @Transactional(readOnly = true)
    public Optional<DebtReasonView> current(Long unitId) {
        access.assertUnit(unitId);
        if (openFees(unitId).isEmpty()) return Optional.empty();
        return reasons.findFirstByUnitIdAndCurrentTrue(unitId).map(DebtReasonService::view);
    }

    /** Crea o actualiza el motivo vigente: el anterior queda en el historial (isCurrent=false). */
    @Transactional
    public DebtReasonView save(Long unitId, DebtReasonRequest r) {
        access.assertUnit(unitId);
        String category = r.category() == null ? "" : r.category().trim().toUpperCase(Locale.ROOT);
        if (!DebtReason.CATEGORIES.contains(category))
            throw new BusinessException("Categoria invalida. Usa: " + String.join(", ", new TreeSet<>(DebtReason.CATEGORIES)));
        String comment = r.comment() == null || r.comment().isBlank() ? null : r.comment().trim();
        if (comment != null && comment.length() > 500) throw new BusinessException("El comentario admite maximo 500 caracteres");
        if ("OTRO".equals(category) && comment == null) throw new BusinessException("Si eliges OTRO, explica el motivo en el comentario");
        var open = openFees(unitId);
        if (open.isEmpty()) throw BusinessException.conflict("El departamento no tiene deuda pendiente");

        var now = DebtReason.now();
        for (var old : reasons.findByUnitIdAndCurrentTrue(unitId)) {
            old.setCurrent(false);
            old.setUpdatedAt(now);
            reasons.save(old);
        }
        var d = new DebtReason();
        d.setBuildingId(open.get(0).getBuildingId());
        d.setUnitId(unitId);
        d.setCategory(category);
        d.setComment(comment);
        d.setSource(CurrentUser.isAdmin() ? DebtReason.ADMIN : DebtReason.RESIDENT);
        d.setCreatedBy(CurrentUser.id());
        d.setCreatedAt(now);
        d.setUpdatedAt(now);
        return view(reasons.save(d));
    }

    /** Historial completo (vigente primero), solo ADMIN del edificio. */
    @Transactional(readOnly = true)
    public List<DebtReasonView> history(Long unitId) {
        if (!CurrentUser.isAdmin()) throw BusinessException.forbidden("Solo el administrador puede ver el historial de motivos");
        access.assertUnit(unitId);
        return reasons.findByUnitIdOrderByCreatedAtDescIdDesc(unitId).stream().map(DebtReasonService::view).toList();
    }

    /** Motivo vigente de cada unidad (para la tabla de saldos). */
    @Transactional(readOnly = true)
    public Map<Long, DebtReasonSummary> currentByUnit(Collection<Long> unitIds) {
        if (unitIds.isEmpty()) return Map.of();
        return reasons.findByUnitIdInAndCurrentTrue(unitIds).stream()
                .collect(Collectors.toMap(DebtReason::getUnitId, DebtReasonService::summary, (a, b) -> a.updatedAt().isAfter(b.updatedAt()) ? a : b));
    }

    /** Al quedar la unidad sin deuda, el motivo vigente se cierra (sigue en el historial). */
    @Transactional
    public void closeIfSettled(Long unitId) {
        if (!openFees(unitId).isEmpty()) return;
        var now = DebtReason.now();
        for (var r : reasons.findByUnitIdAndCurrentTrue(unitId)) {
            r.setCurrent(false);
            r.setUpdatedAt(now);
            reasons.save(r);
        }
    }

    static DebtReasonSummary summary(DebtReason d) {
        return new DebtReasonSummary(d.getCategory(), d.getComment(), d.getSource(), d.getUpdatedAt());
    }

    static DebtReasonView view(DebtReason d) {
        return new DebtReasonView(d.getId(), d.getBuildingId(), d.getUnitId(), d.getCategory(), d.getComment(), d.getSource(),
                d.isCurrent(), d.getCreatedBy(), d.getCreatedAt(), d.getUpdatedAt());
    }
}
