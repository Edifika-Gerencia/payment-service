package com.edifika.payment.infrastructure;

import com.edifika.payment.domain.*;
import org.springframework.data.jpa.repository.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

public interface WaterTariffRepository extends JpaRepository<WaterTariff, Long> {
    Optional<WaterTariff> findByBuildingId(Long buildingId);
}
