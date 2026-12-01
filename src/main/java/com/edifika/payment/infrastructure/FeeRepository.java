package com.edifika.payment.infrastructure;

import com.edifika.payment.domain.*;
import org.springframework.data.jpa.repository.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

public interface FeeRepository extends JpaRepository<Fee, Long> {
    List<Fee> findByBuildingId(Long buildingId);
    List<Fee> findByUnitIdIn(Collection<Long> unitIds);
    List<Fee> findByUnitId(Long unitId);
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from Fee f where f.type = :type and f.referenceId = :ref")
    Optional<Fee> findForUpdateByTypeAndReference(String type, Long ref);
    boolean existsByUnitIdAndPeriodAndType(Long unitId, String period, String type);
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from Fee f where f.id = :id")
    Optional<Fee> findForUpdate(Long id);
}
