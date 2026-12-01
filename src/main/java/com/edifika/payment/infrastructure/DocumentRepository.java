package com.edifika.payment.infrastructure;

import com.edifika.payment.domain.*;
import org.springframework.data.jpa.repository.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

public interface DocumentRepository extends JpaRepository<StoredDocument, Long> {
    List<StoredDocument> findByBuildingIdOrderByCreatedAtDesc(Long buildingId);
    List<StoredDocument> findAllByOrderByCreatedAtDesc();
    List<StoredDocument> findByBuildingIdInAndVisibleToResidentsTrueOrderByCreatedAtDesc(Collection<Long> ids);
}
