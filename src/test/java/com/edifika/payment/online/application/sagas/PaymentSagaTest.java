package com.edifika.payment.online.application.sagas;

import com.edifika.payment.application.PaymentService;
import com.edifika.payment.domain.BuildingDepositAccount;
import com.edifika.payment.domain.Fee;
import com.edifika.payment.domain.Payment;
import com.edifika.payment.infrastructure.BuildingDepositAccountRepository;
import com.edifika.payment.infrastructure.FeeRepository;
import com.edifika.payment.online.application.internal.sagas.PaymentSaga;
import com.edifika.payment.online.domain.exceptions.DebtAlreadyPaidException;
import com.edifika.payment.online.domain.exceptions.PaymentAlreadyInProgressException;
import com.edifika.payment.online.domain.exceptions.PaymentGatewayException;
import com.edifika.payment.online.domain.model.aggregates.OnlinePaymentAttempt;
import com.edifika.payment.online.domain.model.commands.ConfirmOnlinePaymentCommand;
import com.edifika.payment.online.domain.model.commands.RegisterOnlinePaymentCommand;
import com.edifika.payment.online.domain.model.valueobjects.OnlinePaymentStatus;
import com.edifika.payment.online.domain.model.valueobjects.PaymentDeclineReason;
import com.edifika.payment.online.domain.model.valueobjects.PaymentMethod;
import com.edifika.payment.online.domain.model.valueobjects.TransactionStatus;
import com.edifika.payment.online.domain.services.PaymentGateway;
import com.edifika.payment.online.domain.services.PaymentGateway.PaymentGatewayResult;
import com.edifika.payment.online.infrastructure.persistence.jpa.repositories.OnlinePaymentAttemptRepository;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PaymentSagaTest {
    private FeeRepository fees;
    private OnlinePaymentAttemptRepository attempts;
    private BuildingDepositAccountRepository accounts;
    private PaymentService paymentService;
    private PaymentGateway gateway;
    private Access access;
    private PaymentSaga saga;

    /** "BD" en memoria de intentos, para que findByIdempotencyKey / findForUpdate vean lo guardado. */
    private final Map<Long, OnlinePaymentAttempt> store = new HashMap<>();
    private final Map<Long, Fee> feeStore = new HashMap<>();
    private final AtomicLong seq = new AtomicLong(1);

    @BeforeEach
    void setUp() {
        fees = mock(FeeRepository.class);
        attempts = mock(OnlinePaymentAttemptRepository.class);
        accounts = mock(BuildingDepositAccountRepository.class);
        paymentService = mock(PaymentService.class);
        gateway = mock(PaymentGateway.class);
        access = mock(Access.class);
        var tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenAnswer(i -> new SimpleTransactionStatus());
        saga = new PaymentSaga(fees, attempts, accounts, paymentService, gateway, access, tm, "Edifika");

        when(gateway.providerName()).thenReturn("CULQI");
        when(fees.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(feeStore.get(i.<Long>getArgument(0))));
        when(fees.findForUpdate(anyLong())).thenAnswer(i -> Optional.ofNullable(feeStore.get(i.<Long>getArgument(0))));
        when(attempts.saveAndFlush(any())).thenAnswer(i -> persist(i.getArgument(0)));
        when(attempts.save(any())).thenAnswer(i -> persist(i.getArgument(0)));
        when(attempts.findForUpdate(anyLong())).thenAnswer(i -> Optional.ofNullable(store.get(i.<Long>getArgument(0))));
        when(attempts.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(store.get(i.<Long>getArgument(0))));
        when(attempts.findByIdempotencyKey(anyString())).thenAnswer(i -> store.values().stream()
                .filter(a -> a.getIdempotencyKey().equals(i.getArgument(0))).findFirst());
        when(attempts.existsByFeeIdAndStatusIn(anyLong(), any())).thenAnswer(i -> store.values().stream()
                .anyMatch(a -> a.getFeeId().equals(i.getArgument(0)) && a.isActive()));
        // aplicar el pago: suma a la cuota (como PaymentService.applyPayment) y devuelve un Payment con recibo
        when(paymentService.applyPayment(any(), any())).thenAnswer(i -> {
            Fee f = i.getArgument(0);
            PaymentService.PaymentData d = i.getArgument(1);
            f.setPaidAmount(f.getPaidAmount().add(d.amount()));
            f.recalculateStatus();
            var p = new Payment();
            p.setId(500L + seq.incrementAndGet());
            p.setReceiptId(900L);
            p.setMethod(d.method());
            p.setDepositBankName(d.deposit().bankName());
            p.setDepositAccountMasked(d.deposit().accountNumberMasked());
            return p;
        });
        account(1L, "Banco Uno", "Junta Torre A", "191-0001234-0-11");
    }

    private OnlinePaymentAttempt persist(OnlinePaymentAttempt a) {
        if (a.getId() == null) ReflectionTestUtils.setField(a, "id", seq.incrementAndGet());
        store.put(a.getId(), a);
        return a;
    }

    private Fee fee(Long id, Long buildingId, Long unitId, String amount) {
        var f = new Fee();
        f.setId(id);
        f.setBuildingId(buildingId);
        f.setUnitId(unitId);
        f.setPeriod("2026-12");
        f.setType("MAINTENANCE");
        f.setAmount(new BigDecimal(amount));
        f.setDueDate(LocalDate.now().plusDays(10));
        feeStore.put(id, f);
        return f;
    }

    private void account(Long buildingId, String bank, String holder, String number) {
        var a = new BuildingDepositAccount();
        a.setBuildingId(buildingId);
        a.setBankName(bank);
        a.setAccountHolder(holder);
        a.setAccountNumber(number);
        when(accounts.findByBuildingId(buildingId)).thenReturn(Optional.of(a));
    }

    private static RegisterOnlinePaymentCommand cmd(Long feeId, Long userId, String key) {
        return new RegisterOnlinePaymentCommand(feeId, userId, PaymentMethod.CULQI, key, "tkn_test_1", "vecino@test.com");
    }

    private void gatewayApproves() {
        when(gateway.charge(any())).thenReturn(PaymentGatewayResult.approved("chr_ok", "ok", "1111", "Visa"));
    }

    @Test
    void approvedPaymentMarksFeePaidAndStoresPaymentId() {
        var f = fee(15L, 1L, 101L, "250.00");
        gatewayApproves();

        var out = saga.register(cmd(15L, 7L, "key-1"));

        var a = out.attempt();
        assertThat(out.replayed()).isFalse();
        assertThat(a.getStatus()).isEqualTo(OnlinePaymentStatus.APPROVED);
        assertThat(a.getAmount()).isEqualByComparingTo("250.00");
        assertThat(a.getPaymentId()).isNotNull();
        assertThat(a.getReceiptId()).isEqualTo(900L);
        assertThat(f.getStatus()).isEqualTo("PAID");
        var tx = a.latestTransaction().orElseThrow();
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.SUCCESS);
        assertThat(tx.getCardLastFour()).isEqualTo("1111");
        assertThat(tx.getCardBrand()).isEqualTo("Visa");
        // el monto lo pone el servidor (saldo de la cuota), en centimos para la pasarela
        var captor = ArgumentCaptor.forClass(PaymentGateway.ChargeRequest.class);
        verify(gateway).charge(captor.capture());
        assertThat(captor.getValue().amount().toMinorUnits()).isEqualTo(25000);
        assertThat(captor.getValue().description()).isEqualTo("Edifika - Pago de deuda #15");
        var data = ArgumentCaptor.forClass(PaymentService.PaymentData.class);
        verify(paymentService).applyPayment(eq(f), data.capture());
        assertThat(data.getValue().method()).isEqualTo("CULQI");
        assertThat(data.getValue().reference()).isEqualTo("chr_ok");
    }

    @Test
    void amountIsTheFeeBalanceNotTheFullAmount() {
        var f = fee(15L, 1L, 101L, "250.00");
        f.setPaidAmount(new BigDecimal("100.00"));
        f.recalculateStatus();
        gatewayApproves();
        assertThat(saga.register(cmd(15L, 7L, "key-bal")).attempt().getAmount()).isEqualByComparingTo("150.00");
    }

    @Test
    void declinedPaymentLeavesFeeFreeToRetry() {
        var f = fee(15L, 1L, 101L, "250.00");
        when(gateway.charge(any())).thenReturn(PaymentGatewayResult.declined("chr_dec", PaymentDeclineReason.INSUFFICIENT_FUNDS, "sin fondos"));

        var a = saga.register(cmd(15L, 7L, "key-dec")).attempt();

        assertThat(a.getStatus()).isEqualTo(OnlinePaymentStatus.REJECTED);
        assertThat(a.getDeclineReason()).isEqualTo(PaymentDeclineReason.INSUFFICIENT_FUNDS);
        assertThat(a.getPaymentId()).isNull();
        assertThat(f.getStatus()).isEqualTo("PENDING");
        verify(paymentService, never()).applyPayment(any(), any());
        // reintento con otra key: se puede pagar
        gatewayApproves();
        assertThat(saga.register(cmd(15L, 7L, "key-retry")).attempt().getStatus()).isEqualTo(OnlinePaymentStatus.APPROVED);
    }

    @Test
    void replayWithSameKeyDoesNotChargeAgain() {
        fee(15L, 1L, 101L, "250.00");
        gatewayApproves();
        var first = saga.register(cmd(15L, 7L, "key-replay"));
        var second = saga.register(cmd(15L, 7L, "key-replay"));

        assertThat(second.replayed()).isTrue();
        assertThat(second.attempt().getId()).isEqualTo(first.attempt().getId());
        verify(gateway, times(1)).charge(any());
    }

    @Test
    void sameKeyForAnotherDebtIsConflict() {
        fee(15L, 1L, 101L, "250.00");
        fee(16L, 1L, 101L, "80.00");
        gatewayApproves();
        saga.register(cmd(15L, 7L, "key-x"));
        assertThatThrownBy(() -> saga.register(cmd(16L, 7L, "key-x"))).isInstanceOf(IllegalStateException.class);
        verify(gateway, times(1)).charge(any());
    }

    @Test
    void paymentInProgressIsConflict() {
        fee(15L, 1L, 101L, "250.00");
        persist(OnlinePaymentAttempt.start("other", 15L, 8L, 101L, 1L,
                com.edifika.payment.shared.domain.model.valueobjects.Money.pen(new BigDecimal("250.00")), PaymentMethod.CULQI,
                new com.edifika.payment.online.domain.model.valueobjects.DepositAccountSnapshot("B", "H", "****1234")));
        assertThatThrownBy(() -> saga.register(cmd(15L, 7L, "key-2"))).isInstanceOf(PaymentAlreadyInProgressException.class);
        verify(gateway, never()).charge(any());
    }

    @Test
    void paidOrCancelledFeeIsConflict() {
        var f = fee(15L, 1L, 101L, "250.00");
        f.setPaidAmount(new BigDecimal("250.00"));
        f.recalculateStatus();
        assertThatThrownBy(() -> saga.register(cmd(15L, 7L, "k1"))).isInstanceOf(DebtAlreadyPaidException.class);
        var c = fee(16L, 1L, 101L, "50.00");
        c.setStatus("CANCELLED");
        assertThatThrownBy(() -> saga.register(cmd(16L, 7L, "k2"))).isInstanceOf(DebtAlreadyPaidException.class);
        verify(gateway, never()).charge(any());
    }

    @Test
    void readTimeoutLeavesPendingVerificationAndThrows502() {
        var f = fee(15L, 1L, 101L, "250.00");
        when(gateway.charge(any())).thenThrow(PaymentGatewayException.outcomeUnknown("timeout", null));

        assertThatThrownBy(() -> saga.register(cmd(15L, 7L, "key-to")))
                .isInstanceOf(PaymentGatewayException.class)
                .hasMessageContaining("no lo intente de nuevo");

        var a = store.values().iterator().next();
        assertThat(a.getStatus()).isEqualTo(OnlinePaymentStatus.PENDING_VERIFICATION);
        assertThat(a.latestTransaction().orElseThrow().getStatus()).isEqualTo(TransactionStatus.PENDING);
        assertThat(f.getStatus()).isEqualTo("PENDING");
        // la cuota queda bloqueada para otro pago en linea
        assertThatThrownBy(() -> saga.register(cmd(15L, 7L, "key-again"))).isInstanceOf(PaymentAlreadyInProgressException.class);
    }

    @Test
    void unexpectedErrorAlsoLeavesPendingVerification() {
        fee(15L, 1L, 101L, "250.00");
        when(gateway.charge(any())).thenThrow(new RuntimeException("boom"));
        assertThatThrownBy(() -> saga.register(cmd(15L, 7L, "key-boom"))).isInstanceOf(PaymentGatewayException.class);
        assertThat(store.values().iterator().next().getStatus()).isEqualTo(OnlinePaymentStatus.PENDING_VERIFICATION);
    }

    @Test
    void gatewayDownIsTreatedAsGatewayErrorDecline() {
        fee(15L, 1L, 101L, "250.00");
        when(gateway.charge(any())).thenThrow(new PaymentGatewayException("Culqi respondio HTTP 503"));
        var a = saga.register(cmd(15L, 7L, "key-down")).attempt();
        assertThat(a.getStatus()).isEqualTo(OnlinePaymentStatus.REJECTED);
        assertThat(a.getDeclineReason()).isEqualTo(PaymentDeclineReason.GATEWAY_ERROR);
    }

    @Test
    void approvedButLocalSaveFailsIsLoggedAndLeftForVerification() {
        fee(15L, 1L, 101L, "250.00");
        gatewayApproves();
        doThrow(new BusinessException("La cuota esta anulada")).when(paymentService).applyPayment(any(), any());
        assertThatThrownBy(() -> saga.register(cmd(15L, 7L, "key-inc"))).isInstanceOf(BusinessException.class);
        var a = store.values().iterator().next();
        assertThat(a.getStatus()).isEqualTo(OnlinePaymentStatus.PENDING_VERIFICATION);
        assertThat(a.latestWithProviderId().orElseThrow().getProviderTransactionId()).isEqualTo("chr_ok");
    }

    @Test
    void debtOfAnotherUnitIsForbiddenBeforeCharging() {
        fee(15L, 1L, 101L, "250.00");
        doThrow(BusinessException.forbidden("No tienes acceso a este departamento")).when(access).assertUnit(101L);
        assertThatThrownBy(() -> saga.register(cmd(15L, 7L, "key-f")))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(403));
        verify(gateway, never()).charge(any());
        assertThat(store).isEmpty();
    }

    // ---------- Cuenta de deposito ----------

    @Test
    void eachPaymentKeepsTheDepositAccountOfItsBuilding() {
        account(2L, "Banco Dos", "Junta Torre B", "200-0005678-0-22");
        fee(15L, 1L, 101L, "250.00");
        fee(25L, 2L, 201L, "180.00");
        gatewayApproves();

        var a1 = saga.register(cmd(15L, 7L, "k-b1")).attempt();
        var a2 = saga.register(cmd(25L, 9L, "k-b2")).attempt();

        assertThat(a1.getDepositBankName()).isEqualTo("Banco Uno");
        assertThat(a1.getDepositAccountHolder()).isEqualTo("Junta Torre A");
        assertThat(a1.getDepositAccountMasked()).isEqualTo("****4011");
        assertThat(a2.getDepositBankName()).isEqualTo("Banco Dos");
        assertThat(a2.getDepositAccountMasked()).isEqualTo("****8022");
        var data = ArgumentCaptor.forClass(PaymentService.PaymentData.class);
        verify(paymentService, times(2)).applyPayment(any(), data.capture());
        assertThat(data.getAllValues()).extracting(d -> d.deposit().bankName()).containsExactly("Banco Uno", "Banco Dos");
    }

    @Test
    void buildingWithoutDepositAccountIsConflictAndNothingIsCharged() {
        fee(35L, 3L, 301L, "90.00");
        when(accounts.findByBuildingId(3L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> saga.register(cmd(35L, 7L, "k-noacc")))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(409);
                    assertThat(e.getMessage()).isEqualTo("El edificio no tiene cuenta de depósito configurada");
                });
        verify(gateway, never()).charge(any());
    }

    // ---------- Confirmacion manual ----------

    @Test
    void adminConfirmsPendingVerification() {
        var f = fee(15L, 1L, 101L, "250.00");
        when(gateway.charge(any())).thenThrow(PaymentGatewayException.outcomeUnknown("timeout", null));
        assertThatThrownBy(() -> saga.register(cmd(15L, 7L, "k-v"))).isInstanceOf(PaymentGatewayException.class);
        Long id = store.keySet().iterator().next();

        var a = saga.confirmManually(new ConfirmOnlinePaymentCommand(id, true, "CULQI", "chr_panel", "Verificado en el panel"));

        assertThat(a.getStatus()).isEqualTo(OnlinePaymentStatus.APPROVED);
        assertThat(f.getStatus()).isEqualTo("PAID");
        verify(access).assertBuilding(1L);
        // ya decidido -> 409
        assertThatThrownBy(() -> saga.confirmManually(new ConfirmOnlinePaymentCommand(id, false, null, null, null)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void adminRejectsPendingVerificationAndFeeIsFree() {
        var f = fee(15L, 1L, 101L, "250.00");
        when(gateway.charge(any())).thenThrow(PaymentGatewayException.outcomeUnknown("timeout", null));
        assertThatThrownBy(() -> saga.register(cmd(15L, 7L, "k-r"))).isInstanceOf(PaymentGatewayException.class);
        Long id = store.keySet().iterator().next();

        var a = saga.confirmManually(new ConfirmOnlinePaymentCommand(id, false, null, null, "No existe el cargo en Culqi"));

        assertThat(a.getStatus()).isEqualTo(OnlinePaymentStatus.REJECTED);
        assertThat(f.getStatus()).isEqualTo("PENDING");
        verify(paymentService, never()).applyPayment(any(), any());
    }

    @Test
    void processingAttemptCannotBeConfirmedWhileInFlight() {
        fee(15L, 1L, 101L, "250.00");
        var a = persist(OnlinePaymentAttempt.start("k-p", 15L, 7L, 101L, 1L,
                com.edifika.payment.shared.domain.model.valueobjects.Money.pen(new BigDecimal("250.00")), PaymentMethod.CULQI,
                new com.edifika.payment.online.domain.model.valueobjects.DepositAccountSnapshot("B", "H", "****1234")));
        assertThatThrownBy(() -> saga.confirmManually(new ConfirmOnlinePaymentCommand(a.getId(), true, null, null, null)))
                .isInstanceOf(IllegalStateException.class);
    }
}
