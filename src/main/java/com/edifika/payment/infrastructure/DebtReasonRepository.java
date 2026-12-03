package com.edifika.payment.infrastructure;

import com.edifika.payment.domain.DebtReason;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DebtReasonRepository extends JpaRepository<DebtReason, Long> {
    Optional<DebtReason> findFirstByUnitIdAndCurrentTrue(Long unitId);

    /** Para cambiar el vigente sin carreras entre dos PUT simultaneos. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<DebtReason> findByUnitIdAndCurrentTrue(Long unitId);

    List<DebtReason> findByUnitIdOrderByCreatedAtDescIdDesc(Long unitId);

    List<DebtReason> findByUnitIdInAndCurrentTrue(Collection<Long> unitIds);

    List<DebtReason> findByBuildingIdAndCurrentTrue(Long buildingId);
}
