package com.edifika.payment.infrastructure;

import com.edifika.payment.domain.*;
import org.springframework.data.jpa.repository.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

public interface ExpenseRepository extends JpaRepository<Expense, Long> {
    List<Expense> findByBuildingIdOrderByExpenseDateDesc(Long buildingId);
    List<Expense> findAllByOrderByExpenseDateDesc();
}
