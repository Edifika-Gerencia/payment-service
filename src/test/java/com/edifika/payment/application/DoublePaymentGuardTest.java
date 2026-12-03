package com.edifika.payment.application;

import com.edifika.payment.domain.Fee;
import com.edifika.payment.domain.Payment;
import com.edifika.payment.domain.PaymentNotice;
import com.edifika.payment.infrastructure.*;
import com.edifika.payment.interfaces.Dtos.PaymentRequest;
import com.edifika.payment.online.domain.exceptions.PaymentAlreadyInProgressException;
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
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Si una cuota tiene un pago en linea PROCESSING o PENDING_VERIFICATION, los demas flujos de pago responden 409. */
class DoublePaymentGuardTest {
    private FeeRepository fees;
    private PaymentRepository payments;
    private ReceiptRepository receipts;
    private OnlinePaymentAttemptRepository attempts;
    private PaymentNoticeRepository notices;
    private PaymentService paymentService;
    private Fee fee;

    @BeforeEach
    void setUp() {
        fees = mock(FeeRepository.class);
        payments = mock(PaymentRepository.class);
        receipts = mock(ReceiptRepository.class);
        attempts = mock(OnlinePaymentAttemptRepository.class);
        notices = mock(PaymentNoticeRepository.class);
        paymentService = new PaymentService(fees, payments, receipts, mock(BankMovementRepository.class), mock(Access.class), attempts);
        fee = new Fee();
        fee.setId(15L);
        fee.setBuildingId(1L);
        fee.setUnitId(101L);
        fee.setPeriod("2026-12");
        fee.setAmount(new BigDecimal("250.00"));
        fee.setDueDate(LocalDate.now());
        when(fees.findForUpdate(15L)).thenReturn(Optional.of(fee));
        when(fees.findById(15L)).thenReturn(Optional.of(fee));
        when(payments.save(any())).thenAnswer(i -> { Payment p = i.getArgument(0); if (p.getId() == null) p.setId(1L); return p; });
        when(receipts.save(any())).thenAnswer(i -> { var r = (com.edifika.payment.domain.Receipt) i.getArgument(0); if (r.getId() == null) r.setId(2L); return r; });
        TestSecurity.as(1L, "admin@test.com", "ADMIN");
    }

    @AfterEach
    void tearDown() { TestSecurity.clear(); }

    private void onlinePaymentInProgress(boolean inProgress) {
        when(attempts.existsByFeeIdAndStatusIn(eq(15L), any())).thenReturn(inProgress);
    }

    private static PaymentRequest cash() {
        return new PaymentRequest(15L, new BigDecimal("250.00"), "CASH", null, LocalDate.now(), null);
    }

    @Test
    void manualPaymentIsBlockedWhileOnlinePaymentInProgress() {
        onlinePaymentInProgress(true);
        assertThatThrownBy(() -> paymentService.register(cash())).isInstanceOf(PaymentAlreadyInProgressException.class);
        verify(payments, never()).save(any());
    }

    @Test
    void manualPaymentWorksWhenNoOnlinePayment() {
        onlinePaymentInProgress(false);
        var p = paymentService.register(cash());
        assertThat(p.getMethod()).isEqualTo("CASH");
        assertThat(fee.getStatus()).isEqualTo("PAID");
        assertThat(p.getDepositBankName()).isNull();   // los pagos manuales no llevan cuenta de deposito
    }

    @Test
    void noticeConfirmationIsBlockedWhileOnlinePaymentInProgress() {
        onlinePaymentInProgress(true);
        var n = new PaymentNotice();
        n.setId(9L);
        n.setBuildingId(1L);
        n.setUnitId(101L);
        n.setFeeId(15L);
        n.setAmount(new BigDecimal("250.00"));
        n.setMethod("TRANSFER");
        n.setOperationNumber("OP-1");
        n.setPaidDate(LocalDate.now());
        n.setSubmittedBy(5L);
        when(notices.findForUpdate(9L)).thenReturn(Optional.of(n));
        var noticeService = new NoticeService(notices, fees, paymentService, mock(BankService.class), mock(Access.class), mock(NotificationClient.class));

        assertThatThrownBy(() -> noticeService.confirm(9L, null, null)).isInstanceOf(PaymentAlreadyInProgressException.class);
        assertThat(n.getStatus()).isEqualTo("PENDING");
    }

    @Test
    void feeCannotBeCancelledWhileOnlinePaymentInProgress() {
        onlinePaymentInProgress(true);
        var feeService = new FeeService(fees, mock(ResidentialClient.class), mock(Access.class), mock(NotificationClient.class), attempts);
        assertThatThrownBy(() -> feeService.cancel(15L)).isInstanceOf(PaymentAlreadyInProgressException.class);
        assertThat(fee.getStatus()).isEqualTo("PENDING");
    }

    @Test
    void culqiPaymentCannotBeVoided() {
        var p = new Payment();
        p.setId(3L);
        p.setBuildingId(1L);
        p.setMethod("CULQI");
        p.setStatus("REGISTERED");
        when(payments.findById(3L)).thenReturn(Optional.of(p));
        assertThatThrownBy(() -> paymentService.voidPayment(3L, "error"))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(409);
                    assertThat(e.getMessage()).isEqualTo("Los pagos con tarjeta se devuelven con un reembolso, no se anulan");
                });
        assertThat(p.getStatus()).isEqualTo("REGISTERED");
    }
}
