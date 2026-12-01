package com.edifika.payment.application;

import com.edifika.payment.domain.Expense;
import com.edifika.payment.infrastructure.ExpenseRepository;
import com.edifika.payment.interfaces.Dtos.ExpenseRequest;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import com.edifika.payment.shared.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
@Transactional
public class ExpenseService {
    private final ExpenseRepository expenses;

    private final Access access;

    public ExpenseService(ExpenseRepository expenses, Access access) { this.expenses = expenses; this.access = access; }

    public Expense create(ExpenseRequest r) {
        access.assertAnyBuilding(r.buildingId());
        var e = new Expense();
        apply(e, r);
        e.setCreatedBy(CurrentUser.id());
        return expenses.save(e);
    }

    public Expense update(Long id, ExpenseRequest r) {
        var e = expenses.findById(id).orElseThrow(() -> BusinessException.notFound("Gasto no encontrado"));
        access.assertAnyBuilding(e.getBuildingId());
        access.assertAnyBuilding(r.buildingId());
        apply(e, r);
        return expenses.save(e);
    }

    public void delete(Long id) {
        var e = expenses.findById(id).orElseThrow(() -> BusinessException.notFound("Gasto no encontrado"));
        access.assertAnyBuilding(e.getBuildingId());
        expenses.delete(e);
    }

    private void apply(Expense e, ExpenseRequest r) {
        if (r.expenseDate().isAfter(LocalDate.now())) throw new BusinessException("La fecha del gasto no puede ser futura");
        e.setBuildingId(r.buildingId());
        e.setCategory(r.category());
        e.setDescription(r.description().trim());
        e.setSupplier(r.supplier());
        e.setAmount(r.amount());
        e.setExpenseDate(r.expenseDate());
        e.setDocumentId(r.documentId());
    }

    @Transactional(readOnly = true)
    public List<Expense> list(Long buildingId, String category, LocalDate from, LocalDate to) {
        if (!CurrentUser.isSuperAdmin()) {
            if (buildingId != null) access.assertOwnedBuilding(buildingId);
            else if (!CurrentUser.isAdmin()) throw BusinessException.forbidden("Indica el edificio");
        }
        var base = buildingId == null ? expenses.findAllByOrderByExpenseDateDesc() : expenses.findByBuildingIdOrderByExpenseDateDesc(buildingId);
        if (buildingId == null && !CurrentUser.isSuperAdmin()) {
            var mine = access.anyBuildingIds();
            base = base.stream().filter(e -> mine.contains(e.getBuildingId())).toList();
        }
        return base.stream()
                .filter(e -> category == null || category.isBlank() || e.getCategory().equals(category))
                .filter(e -> from == null || !e.getExpenseDate().isBefore(from))
                .filter(e -> to == null || !e.getExpenseDate().isAfter(to)).toList();
    }
}
