package com.edifika.payment.online.infrastructure.persistence.jpa.repositories;

import com.edifika.payment.online.domain.model.aggregates.OnlinePaymentAttempt;
import com.edifika.payment.online.domain.model.valueobjects.OnlinePaymentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface OnlinePaymentAttemptRepository extends JpaRepository<OnlinePaymentAttempt, Long> {
    Optional<OnlinePaymentAttempt> findByIdempotencyKey(String idempotencyKey);

    boolean existsByFeeIdAndStatusIn(Long feeId, Collection<OnlinePaymentStatus> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from OnlinePaymentAttempt a where a.id = :id")
    Optional<OnlinePaymentAttempt> findForUpdate(Long id);

    List<OnlinePaymentAttempt> findByUserIdOrderByCreatedAtDesc(Long userId);

    List<OnlinePaymentAttempt> findByUserIdAndCreatedAtBetweenOrderByCreatedAtDesc(Long userId, LocalDateTime from, LocalDateTime to);

    List<OnlinePaymentAttempt> findByBuildingIdInAndStatusInOrderByCreatedAtAsc(Collection<Long> buildingIds, Collection<OnlinePaymentStatus> statuses);
}
