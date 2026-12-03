package com.edifika.payment.application;

import com.edifika.payment.domain.*;
import com.edifika.payment.infrastructure.*;
import com.edifika.payment.interfaces.Dtos.SettlementRequest;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import com.edifika.payment.support.TestSecurity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Liquidaciones de Culqi y exclusion de pagos CULQI de la conciliacion uno a uno. */
class CulqiSettlementTest {
    private CulqiSettlementRepository settlements;
    private PaymentRepository payments;
    private BankMovementRepository movements;
    private ExpenseRepository expenses;
    private SettlementService service;
    private final Map<Long, Payment> paymentStore = new HashMap<>();

    @BeforeEach
    void setUp() {
        settlements = mock(CulqiSettlementRepository.class);
        payments = mock(PaymentRepository.class);
        movements = mock(BankMovementRepository.class);
        expenses = mock(ExpenseRepository.class);
        service = new SettlementService(settlements, payments, movements, expenses, mock(Access.class));
        when(payments.findForUpdateByIdIn(any())).thenAnswer(i -> {
            Collection<Long> ids = i.getArgument(0);
            return ids.stream().map(paymentStore::get).filter(Objects::nonNull).toList();
        });
        when(payments.findBySettlementId(anyLong())).thenAnswer(i -> paymentStore.values().stream()
                .filter(p -> i.getArgument(0).equals(p.getSettlementId())).toList());
        when(settlements.save(any())).thenAnswer(i -> { CulqiSettlement s = i.getArgument(0); if (s.getId() == null) s.setId(1L); return s; });
        when(expenses.save(any())).thenAnswer(i -> { Expense e = i.getArgument(0); e.setId(77L); return e; });
        TestSecurity.as(1L, "admin@test.com", "ADMIN");
        culqi(11L, 1L, "250.00");
        culqi(12L, 1L, "180.00");
        culqi(13L, 1L, "300.00");
    }

    @AfterEach
    void tearDown() { TestSecurity.clear(); }

    private Payment culqi(Long id, Long building, String amount) {
        var p = new Payment();
        p.setId(id);
        p.setBuildingId(building);
        p.setMethod("CULQI");
        p.setStatus("REGISTERED");
        p.setAmount(new BigDecimal(amount));
        p.setPaymentDate(LocalDate.now());
        paymentStore.put(id, p);
        return p;
    }

    private static SettlementRequest req(List<Long> ids, String gross, String commission, String igv, String net) {
        return new SettlementRequest(1L, LocalDate.now(), "LIQ-001", ids, new BigDecimal(gross), new BigDecimal(commission),
                new BigDecimal(igv), new BigDecimal(net));
    }

    @Test
    void createsSettlementAndLinksPayments() {
        var v = service.create(req(List.of(11L, 12L, 13L), "730.00", "25.11", "4.52", "700.37"));
        assertThat(v.status()).isEqualTo("PENDING");
        assertThat(v.paymentIds()).containsExactly(11L, 12L, 13L);
        assertThat(paymentStore.values()).allMatch(p -> Long.valueOf(1L).equals(p.getSettlementId()));
    }

    @Test
    void paymentOfAnotherBuildingIs409() {
        culqi(21L, 2L, "100.00");
        assertThatThrownBy(() -> service.create(req(List.of(11L, 21L), "350.00", "0", "0", "350.00")))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(409);
                    assertThat(e.getMessage()).contains("otro edificio");
                });
        verify(settlements, never()).save(any());
    }

    @Test
    void nonCulqiOrAlreadySettledPaymentIs409() {
        paymentStore.get(12L).setMethod("TRANSFER");
        assertThatThrownBy(() -> service.create(req(List.of(12L), "180.00", "0", "0", "180.00")))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(409));
        paymentStore.get(13L).setSettlementId(5L);
        assertThatThrownBy(() -> service.create(req(List.of(13L), "300.00", "0", "0", "300.00")))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(409));
    }

    @Test
    void grossMustEqualSumAndNetMustEqualGrossMinusFees() {
        assertThatThrownBy(() -> service.create(req(List.of(11L, 12L), "500.00", "0", "0", "500.00")))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
        assertThatThrownBy(() -> service.create(req(List.of(11L, 12L), "430.00", "14.79", "2.66", "420.00")))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
    }

    @Test
    void matchReconcilesPaymentsAndRecordsCommissionAsExpense() {
        service.create(req(List.of(11L, 12L, 13L), "730.00", "25.11", "4.52", "700.37"));
        var s = new CulqiSettlement();
        s.setId(1L);
        s.setBuildingId(1L);
        s.setCulqiReference("LIQ-001");
        s.setCommissionAmount(new BigDecimal("25.11"));
        s.setIgvAmount(new BigDecimal("4.52"));
        s.setNetAmount(new BigDecimal("700.37"));
        when(settlements.findById(1L)).thenReturn(Optional.of(s));
        when(settlements.findForUpdate(1L)).thenReturn(Optional.of(s));
        var m = new BankMovement();
        m.setId(40L);
        m.setBuildingId(1L);
        m.setAmount(new BigDecimal("700.37"));
        m.setMovementDate(LocalDate.now());
        when(movements.findById(40L)).thenReturn(Optional.of(m));

        var v = service.match(1L, 40L);

        assertThat(v.status()).isEqualTo("MATCHED");
        assertThat(m.getStatus()).isEqualTo("MATCHED");
        assertThat(m.getSettlementId()).isEqualTo(1L);
        assertThat(paymentStore.values()).allMatch(Payment::isReconciled);
        var e = ArgumentCaptor.forClass(Expense.class);
        verify(expenses).save(e.capture());
        assertThat(e.getValue().getAmount()).isEqualByComparingTo("29.63");
        assertThat(e.getValue().getCategory()).isEqualTo("ADMINISTRATIVE");
        assertThat(e.getValue().getSupplier()).isEqualTo("Culqi");
        assertThat(v.expenseId()).isEqualTo(77L);
        // conciliar dos veces -> 409
        assertThatThrownBy(() -> service.match(1L, 40L)).isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getStatus()).isEqualTo(409));
    }

    @Test
    void matchWithDifferentAmountIs400() {
        var s = new CulqiSettlement();
        s.setId(1L);
        s.setBuildingId(1L);
        s.setNetAmount(new BigDecimal("700.37"));
        when(settlements.findById(1L)).thenReturn(Optional.of(s));
        when(settlements.findForUpdate(1L)).thenReturn(Optional.of(s));
        var m = new BankMovement();
        m.setId(40L);
        m.setBuildingId(1L);
        m.setAmount(new BigDecimal("730.00"));
        m.setMovementDate(LocalDate.now());
        when(movements.findById(40L)).thenReturn(Optional.of(m));
        assertThatThrownBy(() -> service.match(1L, 40L)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
    }

    // ---- conciliacion uno a uno: excluye CULQI ----
    @Test
    void manualMatchOfCulqiPaymentIs400AndReferenceLinkIsSkipped() {
        var bankService = new BankService(movements, payments, mock(PaymentService.class), mock(Access.class));
        var m = new BankMovement();
        m.setId(40L);
        m.setBuildingId(1L);
        m.setAmount(new BigDecimal("250.00"));
        when(movements.findById(40L)).thenReturn(Optional.of(m));
        var p = paymentStore.get(11L);
        p.setReference("chr_x");
        when(payments.findById(11L)).thenReturn(Optional.of(p));

        assertThatThrownBy(() -> bankService.match(40L, 11L))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
        assertThat(bankService.tryLinkByReference(p)).isFalse();
        verify(movements, never()).findByBuildingIdOrderByMovementDateDesc(anyLong());
    }
}
