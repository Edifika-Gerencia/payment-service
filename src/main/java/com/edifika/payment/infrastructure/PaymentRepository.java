package com.edifika.payment.infrastructure;

import com.edifika.payment.domain.*;
import org.springframework.data.jpa.repository.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    List<Payment> findByBuildingId(Long buildingId);
    List<Payment> findByUnitIdIn(Collection<Long> unitIds);
    List<Payment> findByFeeId(Long feeId);
    @Query("select p from Payment p where p.buildingId = :b and p.status = 'REGISTERED' and p.reconciled = false and p.method <> 'CASH' and p.method <> 'CULQI'")
    List<Payment> findReconcilable(Long b);

    /** Los pagos con tarjeta (CULQI) se concilian por liquidacion, no uno a uno. */
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id in :ids")
    List<Payment> findForUpdateByIdIn(Collection<Long> ids);

    List<Payment> findBySettlementId(Long settlementId);
}
