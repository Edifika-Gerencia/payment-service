package com.edifika.payment.application;

import com.edifika.payment.domain.BuildingDepositAccount;
import com.edifika.payment.domain.Payment;
import com.edifika.payment.infrastructure.*;
import com.edifika.payment.shared.security.Access;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Los campos nuevos del resumen: cobrado por metodo, Culqi pendiente de liquidar, pagos Culqi y cuenta de deposito. */
class SummaryCulqiFieldsTest {

    private static Payment pay(Long id, String method, String amount, Long settlementId) {
        var p = new Payment();
        p.setId(id);
        p.setFeeId(id);
        p.setBuildingId(1L);
        p.setUnitId(101L);
        p.setMethod(method);
        p.setAmount(new BigDecimal(amount));
        p.setPaymentDate(LocalDate.now());
        p.setReference("chr_" + id);
        p.setSettlementId(settlementId);
        return p;
    }

    @Test
    @SuppressWarnings("unchecked")
    void summaryAndOverviewIncludeCulqiAndDepositAccount() {
        var payments = mock(PaymentRepository.class);
        var accounts = mock(BuildingDepositAccountRepository.class);
        var fees = mock(FeeRepository.class);
        var list = List.of(pay(1L, "CASH", "100.00", null), pay(2L, "CULQI", "250.00", null), pay(3L, "CULQI", "180.00", 9L));
        when(payments.findByBuildingId(1L)).thenReturn(list);
        when(payments.findAll()).thenReturn(list);
        when(fees.findAll()).thenReturn(List.of());
        var a = new BuildingDepositAccount();
        a.setBuildingId(1L);
        a.setBankName("Banco Demo");
        a.setAccountHolder("Junta Torre A");
        a.setAccountNumber("191-0001234-0-11");
        when(accounts.findByBuildingId(1L)).thenReturn(Optional.of(a));
        when(accounts.findByBuildingIdIn(any())).thenReturn(List.of(a));
        var service = new SummaryService(fees, payments, mock(ExpenseRepository.class), mock(WaterReadingRepository.class),
                mock(BankMovementRepository.class), mock(Access.class), accounts);

        var s = service.building(1L, null, null);

        assertThat((Map<String, BigDecimal>) s.get("collectedByMethod"))
                .containsEntry("CASH", new BigDecimal("100.00")).containsEntry("CULQI", new BigDecimal("430.00"));
        assertThat((BigDecimal) s.get("collectedCulqi")).isEqualByComparingTo("430.00");
        assertThat((BigDecimal) s.get("culqiPendingSettlement")).isEqualByComparingTo("250.00");
        assertThat((List<?>) s.get("culqiPayments")).hasSize(2);
        var acc = (Map<String, Object>) s.get("depositAccount");
        assertThat(acc).containsEntry("bankName", "Banco Demo").containsEntry("accountNumberMasked", "****4011");
        assertThat(acc).doesNotContainValue("191-0001234-0-11");
        assertThat((BigDecimal) s.get("totalCollected")).isEqualByComparingTo("530.00");   // campo existente sin cambios

        var row = service.overview().iterator().next();
        assertThat((BigDecimal) row.get("collectedOnline")).isEqualByComparingTo("430.00");
        assertThat((Map<String, Object>) row.get("depositAccount")).containsEntry("accountHolder", "Junta Torre A");
    }
}
