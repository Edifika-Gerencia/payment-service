package com.edifika.payment.online.application.internal.queryservices;

import com.edifika.payment.infrastructure.ReceiptRepository;
import com.edifika.payment.domain.Receipt;
import com.edifika.payment.online.domain.exceptions.PaymentNotFoundException;
import com.edifika.payment.online.domain.model.aggregates.OnlinePaymentAttempt;
import com.edifika.payment.online.domain.model.valueobjects.OnlinePaymentStatus;
import com.edifika.payment.online.infrastructure.persistence.jpa.repositories.OnlinePaymentAttemptRepository;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import com.edifika.payment.shared.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** Consultas de pagos en linea. Dueno (quien pago) o ADMIN del edificio. */
@Service
@Transactional(readOnly = true)
public class OnlinePaymentQueryService {
    private final OnlinePaymentAttemptRepository attempts;
    private final ReceiptRepository receipts;
    private final Access access;

    public OnlinePaymentQueryService(OnlinePaymentAttemptRepository attempts, ReceiptRepository receipts, Access access) {
        this.attempts = attempts;
        this.receipts = receipts;
        this.access = access;
    }

    public OnlinePaymentAttempt get(Long id) {
        var a = attempts.findById(id).orElseThrow(() -> new PaymentNotFoundException(id));
        assertCanSee(a);
        return a;
    }

    public List<OnlinePaymentAttempt> byUser(Long userId, Integer year) {
        boolean admin = CurrentUser.isAdmin();
        if (!admin && !userId.equals(CurrentUser.id())) throw BusinessException.forbidden("Solo puedes ver tus propios pagos");
        var list = year == null ? attempts.findByUserIdOrderByCreatedAtDesc(userId)
                : attempts.findByUserIdAndCreatedAtBetweenOrderByCreatedAtDesc(userId,
                        LocalDateTime.of(year, 1, 1, 0, 0), LocalDateTime.of(year + 1, 1, 1, 0, 0).minusNanos(1));
        if (!admin) return list;
        var mine = access.myBuildingIds();
        return list.stream().filter(a -> mine.contains(a.getBuildingId())).toList();
    }

    /** ADMIN: pagos en curso o en verificacion de sus edificios (los mas antiguos primero). */
    public List<OnlinePaymentAttempt> pendingReview() {
        var mine = access.myBuildingIds();
        return mine.isEmpty() ? List.of() : attempts.findByBuildingIdInAndStatusInOrderByCreatedAtAsc(mine, OnlinePaymentStatus.activeStatuses());
    }

    public Map<Long, String> receiptNumbers(List<OnlinePaymentAttempt> list) {
        var ids = list.stream().map(OnlinePaymentAttempt::getReceiptId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty()) return new java.util.HashMap<>();
        return receipts.findAllById(ids).stream().filter(r -> r.getNumber() != null)
                .collect(Collectors.toMap(Receipt::getId, Receipt::getNumber, (x, y) -> x, java.util.HashMap::new));
    }

    private void assertCanSee(OnlinePaymentAttempt a) {
        if (CurrentUser.isAdmin()) { access.assertBuilding(a.getBuildingId()); return; }
        if (!a.getUserId().equals(CurrentUser.id())) throw BusinessException.forbidden("No tienes acceso a este pago");
    }
}
