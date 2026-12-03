package com.edifika.payment.application;

import com.edifika.payment.domain.DebtReason;
import com.edifika.payment.domain.Fee;
import com.edifika.payment.infrastructure.*;
import com.edifika.payment.interfaces.Dtos.DebtReasonRequest;
import com.edifika.payment.online.infrastructure.persistence.jpa.repositories.OnlinePaymentAttemptRepository;
import com.edifika.payment.shared.client.NotificationClient;
import com.edifika.payment.shared.client.ResidentialClient;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import com.edifika.payment.support.TestSecurity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Motivo de deuda: permisos, validaciones, historial y vigente. */
class DebtReasonServiceTest {
    private final List<DebtReason> store = new ArrayList<>();
    private final List<Fee> unitFees = new ArrayList<>();
    private DebtReasonRepository reasons;
    private FeeRepository fees;
    private Access access;
    private DebtReasonService service;

    @BeforeEach
    void setUp() {
        reasons = mock(DebtReasonRepository.class);
        fees = mock(FeeRepository.class);
        access = mock(Access.class);
        service = new DebtReasonService(reasons, fees, access);
        when(fees.findByUnitId(101L)).thenReturn(unitFees);
        when(reasons.save(any())).thenAnswer(i -> {
            DebtReason d = i.getArgument(0);
            if (d.getId() == null) { d.setId((long) store.size() + 1); store.add(d); }
            return d;
        });
        when(reasons.findByUnitIdAndCurrentTrue(101L)).thenAnswer(i -> store.stream().filter(DebtReason::isCurrent).toList());
        when(reasons.findFirstByUnitIdAndCurrentTrue(101L)).thenAnswer(i -> store.stream().filter(DebtReason::isCurrent).findFirst());
        when(reasons.findByUnitIdOrderByCreatedAtDescIdDesc(101L)).thenAnswer(i -> {
            var l = new ArrayList<>(store);
            l.sort(Comparator.comparing(DebtReason::getId).reversed());
            return l;
        });
        fee("425.00", "0", "PENDING");
    }

    @AfterEach
    void tearDown() { TestSecurity.clear(); }

    private Fee fee(String amount, String paid, String status) {
        var f = new Fee();
        f.setBuildingId(1L);
        f.setUnitId(101L);
        f.setType("MAINTENANCE");
        f.setAmount(new BigDecimal(amount));
        f.setPaidAmount(new BigDecimal(paid));
        f.setDueDate(LocalDate.now().minusDays(10));
        f.setStatus(status);
        unitFees.add(f);
        return f;
    }

    @Test
    void adminRegistersReasonWithSourceAdmin() {
        TestSecurity.as(1L, "admin@test.com", "ADMIN");
        var v = service.save(101L, new DebtReasonRequest("falta_de_liquidez", "  Perdió el trabajo  "));
        assertThat(v.category()).isEqualTo("FALTA_DE_LIQUIDEZ");
        assertThat(v.comment()).isEqualTo("Perdió el trabajo");
        assertThat(v.source()).isEqualTo("ADMIN");
        assertThat(v.current()).isTrue();
        assertThat(v.buildingId()).isEqualTo(1L);
        assertThat(v.createdBy()).isEqualTo(1L);
        verify(access).assertUnit(101L);
    }

    @Test
    void residentRegistersReasonWithSourceResident() {
        TestSecurity.as(7L, "vecino@test.com", "OWNER");
        assertThat(service.save(101L, new DebtReasonRequest("OLVIDO", null)).source()).isEqualTo("RESIDENT");
    }

    @Test
    void updateKeepsHistoryAndOnlyOneIsCurrent() {
        TestSecurity.as(7L, "vecino@test.com", "OWNER");
        service.save(101L, new DebtReasonRequest("OLVIDO", null));
        TestSecurity.as(1L, "admin@test.com", "ADMIN");
        service.save(101L, new DebtReasonRequest("VIAJE_O_AUSENCIA", "Viaja hasta enero"));

        assertThat(store).hasSize(2);
        assertThat(store.stream().filter(DebtReason::isCurrent)).singleElement()
                .satisfies(d -> assertThat(d.getCategory()).isEqualTo("VIAJE_O_AUSENCIA"));
        var history = service.history(101L);
        assertThat(history).extracting(h -> h.category()).containsExactly("VIAJE_O_AUSENCIA", "OLVIDO");
        assertThat(history).extracting(h -> h.source()).containsExactly("ADMIN", "RESIDENT");
        assertThat(service.current(101L)).get().satisfies(c -> assertThat(c.category()).isEqualTo("VIAJE_O_AUSENCIA"));
    }

    @Test
    void validations() {
        TestSecurity.as(1L, "admin@test.com", "ADMIN");
        assertThatThrownBy(() -> service.save(101L, new DebtReasonRequest("OTRO", "  ")))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(400);
                    assertThat(e.getMessage()).contains("OTRO");
                });
        assertThatThrownBy(() -> service.save(101L, new DebtReasonRequest("NO_EXISTE", null)))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
        assertThatThrownBy(() -> service.save(101L, new DebtReasonRequest("OLVIDO", "x".repeat(501))))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
        assertThat(service.save(101L, new DebtReasonRequest("OTRO", "Reclamo por medidor")).category()).isEqualTo("OTRO");
    }

    @Test
    void unitWithoutDebtIs409AndCurrentIsEmpty() {
        TestSecurity.as(1L, "admin@test.com", "ADMIN");
        unitFees.clear();
        fee("425.00", "425.00", "PAID");
        assertThatThrownBy(() -> service.save(101L, new DebtReasonRequest("OLVIDO", null)))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(409));
        assertThat(service.current(101L)).isEmpty();
    }

    @Test
    void otherUnitOrBuildingIs403() {
        TestSecurity.as(7L, "vecino@test.com", "OWNER");
        doThrow(BusinessException.forbidden("No tienes acceso a este departamento")).when(access).assertUnit(202L);
        assertThatThrownBy(() -> service.save(202L, new DebtReasonRequest("OLVIDO", null)))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(403));
        assertThatThrownBy(() -> service.current(202L))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(403));
    }

    @Test
    void historyIsOnlyForAdmin() {
        TestSecurity.as(7L, "vecino@test.com", "OWNER");
        assertThatThrownBy(() -> service.history(101L))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(403));
    }

    @Test
    void currentReasonIsClosedWhenUnitIsSettled() {
        TestSecurity.as(1L, "admin@test.com", "ADMIN");
        service.save(101L, new DebtReasonRequest("OLVIDO", null));
        service.closeIfSettled(101L); // aun debe: no cambia
        assertThat(store.get(0).isCurrent()).isTrue();

        unitFees.get(0).setPaidAmount(new BigDecimal("425.00"));
        unitFees.get(0).setStatus("PAID");
        service.closeIfSettled(101L);
        assertThat(store.get(0).isCurrent()).isFalse();
        assertThat(service.history(101L)).hasSize(1); // sigue en el historial
    }

    @Test
    void feeListCarriesCurrentReasonOnlyOnFeesWithBalance() {
        TestSecurity.as(1L, "admin@test.com", "ADMIN");
        service.save(101L, new DebtReasonRequest("PROBLEMA_CON_EL_PAGO", "La tarjeta fue rechazada"));
        var paid = fee("100.00", "100.00", "PAID");
        paid.setPeriod("2026-09");
        unitFees.get(0).setPeriod("2026-10");
        when(reasons.findByUnitIdInAndCurrentTrue(any())).thenAnswer(i -> store.stream().filter(DebtReason::isCurrent).toList());
        when(access.myUnitIds()).thenReturn(Set.of(101L));
        when(fees.findByUnitIdIn(any())).thenReturn(unitFees);
        var feeService = new FeeService(fees, mock(ResidentialClient.class), access, mock(NotificationClient.class),
                mock(OnlinePaymentAttemptRepository.class));
        feeService.setDebtReasons(service);

        var list = feeService.list(1L, null, null, null);
        assertThat(list).filteredOn(v -> v.balance().signum() > 0).singleElement()
                .satisfies(v -> {
                    assertThat(v.debtReason().category()).isEqualTo("PROBLEMA_CON_EL_PAGO");
                    assertThat(v.debtReason().source()).isEqualTo("ADMIN");
                    assertThat(v.debtReason().updatedAt()).isNotNull();
                });
        assertThat(list).filteredOn(v -> v.balance().signum() == 0).singleElement().satisfies(v -> assertThat(v.debtReason()).isNull());
    }

    @Test
    void summaryCountsDebtorsByReasonCategory() {
        var summary = new SummaryService(fees, mock(PaymentRepository.class), mock(ExpenseRepository.class),
                mock(WaterReadingRepository.class), mock(BankMovementRepository.class), access, mock(BuildingDepositAccountRepository.class));
        summary.setDebtReasons(reasons);
        var other = new Fee();
        other.setBuildingId(1L);
        other.setUnitId(202L);
        other.setAmount(new BigDecimal("50"));
        other.setPaidAmount(BigDecimal.ZERO);
        other.setStatus("PENDING");
        var settled = new Fee();
        settled.setBuildingId(1L);
        settled.setUnitId(303L);
        settled.setAmount(new BigDecimal("50"));
        settled.setPaidAmount(new BigDecimal("50"));
        settled.setStatus("PAID");
        when(fees.findByBuildingId(1L)).thenReturn(List.of(unitFees.get(0), other, settled));
        var r = new DebtReason();
        r.setUnitId(101L);
        r.setCategory("OLVIDO");
        r.setCurrent(true);
        when(reasons.findByBuildingIdAndCurrentTrue(1L)).thenReturn(List.of(r));

        assertThat(summary.debtorsByReason(1L)).containsExactlyInAnyOrderEntriesOf(Map.of("OLVIDO", 1L, "SIN_MOTIVO", 1L));
    }
}
