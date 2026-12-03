package com.edifika.payment.application;

import com.edifika.payment.domain.*;
import com.edifika.payment.infrastructure.*;
import com.edifika.payment.shared.security.Access;
import com.edifika.payment.shared.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

/** Indicadores financieros calculados a partir de cuotas, pagos y gastos reales. */
@Service
@Transactional(readOnly = true)
public class SummaryService {

    private final FeeRepository fees;
    private final PaymentRepository payments;
    private final ExpenseRepository expenses;
    private final WaterReadingRepository water;
    private final BankMovementRepository bank;
    private final Access access;
    private final BuildingDepositAccountRepository depositAccounts;

    public SummaryService(FeeRepository fees, PaymentRepository payments, ExpenseRepository expenses,
                          WaterReadingRepository water, BankMovementRepository bank, Access access,
                          BuildingDepositAccountRepository depositAccounts) {
        this.depositAccounts = depositAccounts;
        this.fees = fees;
        this.payments = payments;
        this.expenses = expenses;
        this.water = water;
        this.bank = bank;
        this.access = access;
    }

    private static BigDecimal sum(Collection<BigDecimal> xs) { return xs.stream().reduce(BigDecimal.ZERO, BigDecimal::add); }
    private static BigDecimal pct(BigDecimal a, BigDecimal b) {
        return b.signum() == 0 ? BigDecimal.ZERO : a.multiply(BigDecimal.valueOf(100)).divide(b, 2, RoundingMode.HALF_UP);
    }

    /** Opcional (setter) para no cambiar el constructor que usan los tests existentes. */
    private com.edifika.payment.infrastructure.DebtReasonRepository debtReasons;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setDebtReasons(com.edifika.payment.infrastructure.DebtReasonRepository debtReasons) { this.debtReasons = debtReasons; }

    /**
     * Departamentos con saldo pendiente (misma base que la tabla "Residentes con saldos pendientes") agrupados por la
     * categoria de su motivo vigente; SIN_MOTIVO los que aun no tienen uno.
     */
    Map<String, Long> debtorsByReason(Long buildingId) {
        var debtorUnits = fees.findByBuildingId(buildingId).stream()
                .filter(f -> ("PENDING".equals(f.getStatus()) || "PARTIAL".equals(f.getStatus())) && f.getBalance().signum() > 0)
                .map(Fee::getUnitId).collect(java.util.stream.Collectors.toSet());
        Map<Long, String> reasonByUnit = new HashMap<>();
        if (debtReasons != null) {
            debtReasons.findByBuildingIdAndCurrentTrue(buildingId)
                    .forEach(r -> reasonByUnit.put(r.getUnitId(), r.getCategory()));
        }
        Map<String, Long> out = new TreeMap<>();
        for (Long unit : debtorUnits) out.merge(reasonByUnit.getOrDefault(unit, "SIN_MOTIVO"), 1L, Long::sum);
        return out;
    }

    /** Resumen financiero de un edificio (solo administrador). */
    public Map<String, Object> building(Long buildingId, String from, String to) {
        access.assertAnyBuilding(buildingId);
        String fromPeriod = from == null || from.isBlank() ? null : from;
        String toPeriod = to == null || to.isBlank() ? null : to;
        var allFees = fees.findByBuildingId(buildingId).stream().filter(f -> !"CANCELLED".equals(f.getStatus()))
                .filter(f -> fromPeriod == null || f.getPeriod().compareTo(fromPeriod) >= 0)
                .filter(f -> toPeriod == null || f.getPeriod().compareTo(toPeriod) <= 0).toList();
        var okPayments = payments.findByBuildingId(buildingId).stream().filter(p -> "REGISTERED".equals(p.getStatus()))
                .filter(p -> fromPeriod == null || YearMonth.from(p.getPaymentDate()).toString().compareTo(fromPeriod) >= 0)
                .filter(p -> toPeriod == null || YearMonth.from(p.getPaymentDate()).toString().compareTo(toPeriod) <= 0).toList();
        var allExp = expenses.findByBuildingIdOrderByExpenseDateDesc(buildingId).stream()
                .filter(e -> fromPeriod == null || YearMonth.from(e.getExpenseDate()).toString().compareTo(fromPeriod) >= 0)
                .filter(e -> toPeriod == null || YearMonth.from(e.getExpenseDate()).toString().compareTo(toPeriod) <= 0).toList();

        BigDecimal billed = sum(allFees.stream().map(Fee::getAmount).toList());
        BigDecimal collectedOnFees = sum(allFees.stream().map(Fee::getPaidAmount).toList());
        BigDecimal pending = billed.subtract(collectedOnFees);
        LocalDate today = LocalDate.now();
        BigDecimal overdue = sum(allFees.stream().filter(f -> !"PAID".equals(f.getStatus()) && f.getDueDate().isBefore(today)).map(Fee::getBalance).toList());
        BigDecimal collected = sum(okPayments.stream().map(Payment::getAmount).toList());
        BigDecimal totalExpenses = sum(allExp.stream().map(Expense::getAmount).toList());

        Map<String, BigDecimal> byCategory = new TreeMap<>();
        allExp.forEach(e -> byCategory.merge(e.getCategory(), e.getAmount(), BigDecimal::add));

        // serie mensual: ultimos 6 meses
        List<Map<String, Object>> monthly = new ArrayList<>();
        YearMonth now = YearMonth.now();
        for (int i = 5; i >= 0; i--) {
            YearMonth ym = now.minusMonths(i);
            String key = ym.toString();
            monthly.add(Map.of("period", key,
                    "billed", sum(fees.findByBuildingId(buildingId).stream().filter(f -> !"CANCELLED".equals(f.getStatus()) && f.getPeriod().equals(key)).map(Fee::getAmount).toList()),
                    "collected", sum(payments.findByBuildingId(buildingId).stream().filter(p -> "REGISTERED".equals(p.getStatus()) && YearMonth.from(p.getPaymentDate()).equals(ym)).map(Payment::getAmount).toList()),
                    "expenses", sum(expenses.findByBuildingIdOrderByExpenseDateDesc(buildingId).stream().filter(e -> YearMonth.from(e.getExpenseDate()).equals(ym)).map(Expense::getAmount).toList())));
        }

        // morosidad por departamento
        Map<Long, BigDecimal> debtByUnit = new HashMap<>();
        // una deuda vencida sigue pendiente aunque sea anterior al periodo elegido
        fees.findByBuildingId(buildingId).stream()
                .filter(f -> !"CANCELLED".equals(f.getStatus()) && !"PAID".equals(f.getStatus()) && f.getDueDate().isBefore(today))
                .forEach(f -> debtByUnit.merge(f.getUnitId(), f.getBalance(), BigDecimal::add));
        var debtors = debtByUnit.entrySet().stream().sorted(Map.Entry.<Long, BigDecimal>comparingByValue().reversed()).limit(10)
                .map(en -> Map.<String, Object>of("unitId", en.getKey(), "overdueAmount", en.getValue())).toList();

        var readings = water.findByBuildingIdOrderByPeriodDescUnitIdAsc(buildingId).stream()
                .filter(r -> fromPeriod == null || r.getPeriod().compareTo(fromPeriod) >= 0)
                .filter(r -> toPeriod == null || r.getPeriod().compareTo(toPeriod) <= 0).toList();
        var movs = bank.findByBuildingIdOrderByMovementDateDesc(buildingId);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("buildingId", buildingId);
        out.put("totalBilled", billed);
        out.put("totalCollected", collected);
        out.put("totalPending", pending);
        out.put("totalOverdue", overdue);
        out.put("collectionRate", pct(collectedOnFees, billed));
        out.put("overdueRate", pct(overdue, billed));
        out.put("totalExpenses", totalExpenses);
        out.put("balance", collected.subtract(totalExpenses));
        out.put("expensesByCategory", byCategory);
        out.put("monthly", monthly);
        out.put("topDebtors", debtors);
        out.put("waterConsumptionM3", sum(readings.stream().map(WaterReading::getConsumption).toList()));
        out.put("waterBilled", sum(readings.stream().map(WaterReading::getAmount).toList()));
        out.put("bankUnmatched", movs.stream().filter(m -> "UNMATCHED".equals(m.getStatus())).count());
        out.put("bankMatched", movs.stream().filter(m -> "MATCHED".equals(m.getStatus())).count());
        out.put("paymentsNotReconciled", payments.findReconcilable(buildingId).size());
        // ---- nuevos: pagos en linea (Culqi) y cuenta de deposito referencial ----
        Map<String, BigDecimal> byMethod = new TreeMap<>();
        okPayments.forEach(p -> byMethod.merge(p.getMethod(), p.getAmount(), BigDecimal::add));
        var culqiInPeriod = okPayments.stream().filter(p -> PaymentService.CULQI.equals(p.getMethod()))
                .sorted(Comparator.comparing(Payment::getPaymentDate).thenComparing(Payment::getId)).toList();
        out.put("collectedByMethod", byMethod);
        out.put("collectedCulqi", sum(culqiInPeriod.stream().map(Payment::getAmount).toList()));
        // lo cobrado con tarjeta que todavia no llego en una liquidacion (no depende del periodo)
        out.put("culqiPendingSettlement", sum(payments.findByBuildingId(buildingId).stream()
                .filter(p -> PaymentService.CULQI.equals(p.getMethod()) && "REGISTERED".equals(p.getStatus()) && p.getSettlementId() == null)
                .map(Payment::getAmount).toList()));
        out.put("culqiPayments", culqiInPeriod.stream().map(SummaryService::culqiRow).toList());
        out.put("depositAccount", depositAccount(buildingId));
        out.put("debtorsByReason", debtorsByReason(buildingId));
        return out;
    }

    private Map<String, Object> depositAccount(Long buildingId) {
        return depositAccounts.findByBuildingId(buildingId).map(SummaryService::accountRow).orElse(null);
    }

    /** Solo datos referenciales y el numero enmascarado (el resumen tambien llega a report-service). */
    private static Map<String, Object> accountRow(BuildingDepositAccount a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bankName", a.getBankName());
        m.put("accountHolder", a.getAccountHolder());
        m.put("accountNumberMasked", a.getAccountNumberMasked());
        m.put("referential", true);
        return m;
    }

    private static Map<String, Object> culqiRow(Payment p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("paymentId", p.getId());
        m.put("feeId", p.getFeeId());
        m.put("unitId", p.getUnitId());
        m.put("amount", p.getAmount());
        m.put("paymentDate", p.getPaymentDate());
        m.put("operationId", p.getReference());
        m.put("cardBrand", p.getCardBrand());
        m.put("cardLastFour", p.getCardLastFour());
        m.put("receiptId", p.getReceiptId());
        m.put("settlementId", p.getSettlementId());
        m.put("reconciled", p.isReconciled());
        return m;
    }

    /** Resumen personal del residente: deuda, vencido y proximo vencimiento de sus departamentos. */
    public Collection<Map<String, Object>> overview() {
        Map<Long, Map<String, Object>> out = new TreeMap<>();
        java.util.function.Function<Long, Map<String, Object>> row = id -> out.computeIfAbsent(id, k -> new LinkedHashMap<>(Map.of(
                "buildingId", k, "billed", BigDecimal.ZERO, "collected", BigDecimal.ZERO, "overdue", BigDecimal.ZERO,
                "expenses", BigDecimal.ZERO, "expenseCount", 0, "lastExpense", "", "collectedOnline", BigDecimal.ZERO)));
        LocalDate today = LocalDate.now();
        for (var f : fees.findAll()) {
            if ("CANCELLED".equals(f.getStatus())) continue;
            var r = row.apply(f.getBuildingId());
            r.merge("billed", f.getAmount(), (a, b) -> ((BigDecimal) a).add((BigDecimal) b));
            r.merge("collected", f.getPaidAmount(), (a, b) -> ((BigDecimal) a).add((BigDecimal) b));
            if (f.getDueDate().isBefore(today)) r.merge("overdue", f.getBalance(), (a, b) -> ((BigDecimal) a).add((BigDecimal) b));
        }
        for (var e : expenses.findAll()) {
            var r = row.apply(e.getBuildingId());
            r.merge("expenses", e.getAmount(), (a, b) -> ((BigDecimal) a).add((BigDecimal) b));
            r.merge("expenseCount", 1, (a, b) -> (Integer) a + (Integer) b);
            String d = e.getExpenseDate().toString();
            if (d.compareTo((String) r.get("lastExpense")) > 0) r.put("lastExpense", d);
        }
        // nuevos: cobrado con tarjeta (Culqi) y cuenta de deposito referencial por edificio
        for (var p : payments.findAll()) {
            if (!PaymentService.CULQI.equals(p.getMethod()) || !"REGISTERED".equals(p.getStatus())) continue;
            row.apply(p.getBuildingId()).merge("collectedOnline", p.getAmount(), (a, b) -> ((BigDecimal) a).add((BigDecimal) b));
        }
        var accounts = depositAccounts.findByBuildingIdIn(out.keySet()).stream()
                .collect(Collectors.toMap(BuildingDepositAccount::getBuildingId, SummaryService::accountRow));
        out.forEach((id, r) -> r.put("depositAccount", accounts.get(id)));
        return out.values();
    }

    public Map<String, Object> mine() {
        var units = CurrentUser.isAdmin() ? Set.<Long>of() : access.myUnitIds();
        var myFees = units.isEmpty() ? List.<Fee>of() : fees.findByUnitIdIn(units).stream().filter(f -> !"CANCELLED".equals(f.getStatus())).toList();
        LocalDate today = LocalDate.now();
        var open = myFees.stream().filter(f -> !"PAID".equals(f.getStatus())).toList();
        BigDecimal pending = sum(open.stream().map(Fee::getBalance).toList());
        BigDecimal overdue = sum(open.stream().filter(f -> f.getDueDate().isBefore(today)).map(Fee::getBalance).toList());
        var next = open.stream().filter(f -> !f.getDueDate().isBefore(today)).min(Comparator.comparing(Fee::getDueDate));
        BigDecimal paid = sum(myFees.stream().map(Fee::getPaidAmount).toList());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("unitIds", units);
        out.put("totalPending", pending);
        out.put("totalOverdue", overdue);
        out.put("totalPaid", paid);
        out.put("openFees", open.size());
        out.put("nextDueDate", next.map(Fee::getDueDate).orElse(null));
        return out;
    }
}
