package com.edifika.payment.infrastructure;

import com.edifika.payment.domain.*;
import org.springframework.data.jpa.repository.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

public interface BankMovementRepository extends JpaRepository<BankMovement, Long> {
    List<BankMovement> findByBuildingIdOrderByMovementDateDesc(Long buildingId);
    List<BankMovement> findAllByOrderByMovementDateDesc();
    boolean existsByBuildingIdAndMovementDateAndAmountAndReference(Long b, LocalDate d, BigDecimal amount, String ref);
    Optional<BankMovement> findByPaymentId(Long paymentId);
}
