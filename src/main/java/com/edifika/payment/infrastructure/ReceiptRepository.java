package com.edifika.payment.infrastructure;

import com.edifika.payment.domain.*;
import org.springframework.data.jpa.repository.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

public interface ReceiptRepository extends JpaRepository<Receipt, Long> {
    List<Receipt> findByBuildingIdOrderByIdDesc(Long buildingId);
    List<Receipt> findByUnitIdInOrderByIdDesc(Collection<Long> unitIds);
    List<Receipt> findAllByOrderByIdDesc();
    Optional<Receipt> findByPaymentId(Long paymentId);
}
