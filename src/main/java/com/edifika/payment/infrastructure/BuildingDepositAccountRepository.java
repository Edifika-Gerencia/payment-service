package com.edifika.payment.infrastructure;

import com.edifika.payment.domain.BuildingDepositAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BuildingDepositAccountRepository extends JpaRepository<BuildingDepositAccount, Long> {
    Optional<BuildingDepositAccount> findByBuildingId(Long buildingId);
    List<BuildingDepositAccount> findByBuildingIdIn(Collection<Long> buildingIds);
}
