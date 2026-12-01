package com.edifika.payment.infrastructure;

import com.edifika.payment.domain.*;
import org.springframework.data.jpa.repository.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

public interface WaterReadingRepository extends JpaRepository<WaterReading, Long> {
    List<WaterReading> findByBuildingIdOrderByPeriodDescUnitIdAsc(Long buildingId);
    List<WaterReading> findByUnitIdInOrderByPeriodDesc(Collection<Long> unitIds);
    List<WaterReading> findAllByOrderByPeriodDescUnitIdAsc();
    List<WaterReading> findByUnitIdOrderByPeriodDesc(Long unitId);
    boolean existsByUnitIdAndPeriod(Long unitId, String period);
}
