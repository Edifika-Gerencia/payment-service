package com.edifika.payment.infrastructure;

import com.edifika.payment.domain.CulqiSettlement;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface CulqiSettlementRepository extends JpaRepository<CulqiSettlement, Long> {
    List<CulqiSettlement> findByBuildingIdOrderBySettlementDateDescIdDesc(Long buildingId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from CulqiSettlement s where s.id = :id")
    Optional<CulqiSettlement> findForUpdate(Long id);
}
