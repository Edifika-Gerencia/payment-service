package com.edifika.payment.infrastructure;

import com.edifika.payment.domain.PaymentNotice;
import org.springframework.data.jpa.repository.*;

import java.util.*;

public interface PaymentNoticeRepository extends JpaRepository<PaymentNotice, Long> {
    List<PaymentNotice> findByBuildingIdOrderBySubmittedAtDesc(Long buildingId);
    List<PaymentNotice> findAllByOrderBySubmittedAtDesc();
    List<PaymentNotice> findByUnitIdInOrderBySubmittedAtDesc(Collection<Long> unitIds);
    boolean existsByFeeIdAndOperationNumberIgnoreCaseAndStatusIn(Long feeId, String operationNumber, Collection<String> statuses);
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select n from PaymentNotice n where n.id = :id")
    Optional<PaymentNotice> findForUpdate(Long id);
}
