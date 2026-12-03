package com.edifika.payment.online.domain;

import com.edifika.payment.domain.Fee;
import com.edifika.payment.online.domain.model.aggregates.OnlinePaymentAttempt;
import com.edifika.payment.online.domain.model.commands.RegisterOnlinePaymentCommand;
import com.edifika.payment.online.domain.model.entities.PaymentTransaction;
import com.edifika.payment.online.domain.model.valueobjects.*;
import com.edifika.payment.shared.domain.model.valueobjects.Email;
import com.edifika.payment.shared.domain.model.valueobjects.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.*;

class OnlinePaymentDomainTest {

    private static OnlinePaymentAttempt attempt() {
        return OnlinePaymentAttempt.start("k", 1L, 2L, 3L, 4L, Money.pen(new BigDecimal("10.00")), PaymentMethod.CULQI,
                new DepositAccountSnapshot("Banco", "Junta", "****1234"));
    }

    // ---- Intento de pago (Payment de la especificacion) ----
    @Test
    void attemptStartsProcessingAndIsActive() {
        var a = attempt();
        assertThat(a.getStatus()).isEqualTo(OnlinePaymentStatus.PROCESSING);
        assertThat(a.isActive()).isTrue();
        assertThat(a.isSameRequest(1L, 2L, PaymentMethod.CULQI)).isTrue();
        assertThat(a.isSameRequest(9L, 2L, PaymentMethod.CULQI)).isFalse();
        assertThat(a.isSameRequest(1L, 9L, PaymentMethod.CULQI)).isFalse();
    }

    @Test
    void approveAndRejectAreFinal() {
        var a = attempt();
        a.approve(10L, 20L, PaymentTransaction.success("CULQI", "chr", "ok").recordCard("1111", "Visa"));
        assertThat(a.getStatus()).isEqualTo(OnlinePaymentStatus.APPROVED);
        assertThat(a.getPaymentId()).isEqualTo(10L);
        assertThatThrownBy(() -> a.reject(PaymentDeclineReason.GENERIC_DECLINE, null)).isInstanceOf(IllegalStateException.class);

        var b = attempt();
        b.reject(null, null);
        assertThat(b.getDeclineReason()).isEqualTo(PaymentDeclineReason.GENERIC_DECLINE);
        assertThatThrownBy(() -> b.approve(1L, 1L, null)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void pendingVerificationIsStillActive() {
        var a = attempt();
        a.markPendingVerification(PaymentTransaction.pending("CULQI", null, "timeout"));
        assertThat(a.getStatus()).isEqualTo(OnlinePaymentStatus.PENDING_VERIFICATION);
        assertThat(a.isActive()).isTrue();
        a.approve(1L, 2L, PaymentTransaction.success("MANUAL", "chr", "ok"));
        assertThat(a.isActive()).isFalse();
    }

    @Test
    void attemptRequiresPositiveAmountAndDepositAccount() {
        assertThatThrownBy(() -> OnlinePaymentAttempt.start("k", 1L, 2L, 3L, 4L, Money.pen(BigDecimal.ZERO), PaymentMethod.CULQI,
                new DepositAccountSnapshot("B", "H", "****1"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OnlinePaymentAttempt.start("k", 1L, 2L, 3L, 4L, Money.pen(BigDecimal.TEN), PaymentMethod.CULQI, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void transactionIgnoresInvalidCardDigits() {
        var t = PaymentTransaction.success("CULQI", "chr", "ok").recordCard("41111111", "Visa");
        assertThat(t.getCardLastFour()).isNull();
    }

    // ---- Cuota (Debt de la especificacion) ----
    @Test
    void feeStatusFollowsPaidAmount() {
        var f = new Fee();
        f.setAmount(new BigDecimal("250.00"));
        f.recalculateStatus();
        assertThat(f.getStatus()).isEqualTo("PENDING");
        f.setPaidAmount(new BigDecimal("100.00"));
        f.recalculateStatus();
        assertThat(f.getStatus()).isEqualTo("PARTIAL");
        assertThat(f.getBalance()).isEqualByComparingTo("150.00");
        f.setPaidAmount(new BigDecimal("250.00"));
        f.recalculateStatus();
        assertThat(f.getStatus()).isEqualTo("PAID");
    }

    // ---- RegisterOnlinePaymentCommand ----
    @Test
    void commandValidatesRequiredFields() {
        assertThatThrownBy(() -> new RegisterOnlinePaymentCommand(1L, 2L, PaymentMethod.CULQI, null, "tkn", "a@b.com"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Idempotency-Key");
        assertThatThrownBy(() -> new RegisterOnlinePaymentCommand(1L, 2L, PaymentMethod.CULQI, "x".repeat(101), "tkn", "a@b.com"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RegisterOnlinePaymentCommand(1L, 2L, PaymentMethod.CULQI, "k", " ", "a@b.com"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("token");
        assertThatThrownBy(() -> new RegisterOnlinePaymentCommand(1L, 2L, PaymentMethod.CULQI, "k", "tkn", "no-es-email"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RegisterOnlinePaymentCommand(null, 2L, PaymentMethod.CULQI, "k", "tkn", "a@b.com"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void commandTrimsKeyAndToken() {
        var c = new RegisterOnlinePaymentCommand(1L, 2L, PaymentMethod.CULQI, "  key  ", " tkn ", " a@b.com ");
        assertThat(c.idempotencyKey()).isEqualTo("key");
        assertThat(c.gatewayToken()).isEqualTo("tkn");
        assertThat(c.payerEmail()).isEqualTo("a@b.com");
    }

    @Test
    void paymentMethodFromValueIsCaseInsensitive() {
        assertThat(PaymentMethod.fromValue("culqi")).isEqualTo(PaymentMethod.CULQI);
        assertThatThrownBy(() -> PaymentMethod.fromValue("BITCOIN")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("CULQI");
    }

    // ---- Value objects ----
    @Test
    void moneyAndEmail() {
        assertThat(Money.pen(new BigDecimal("250.50")).toMinorUnits()).isEqualTo(25050);
        assertThat(Money.pen(new BigDecimal("10")).toMinorUnits()).isEqualTo(1000);
        assertThatThrownBy(() -> Money.pen(new BigDecimal("1.005"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.pen(new BigDecimal("-1"))).isInstanceOf(IllegalArgumentException.class);
        assertThat(Email.isValid("vecino@edifika.com")).isTrue();
        assertThat(Email.isValid("vecino @edifika.com")).isFalse();
        assertThat(Email.isValid("vecino@edifika")).isFalse();
    }

    @Test
    void declineReasonsHaveUserMessages() {
        assertThat(PaymentDeclineReason.INSUFFICIENT_FUNDS.userMessage()).isEqualTo("La tarjeta no tiene fondos suficientes.");
        for (var r : PaymentDeclineReason.values()) assertThat(r.userMessage()).isNotBlank();
    }
}
