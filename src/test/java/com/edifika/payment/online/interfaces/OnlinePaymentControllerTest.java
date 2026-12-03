package com.edifika.payment.online.interfaces;

import com.edifika.payment.online.application.internal.queryservices.OnlinePaymentQueryService;
import com.edifika.payment.online.application.internal.sagas.PaymentSaga;
import com.edifika.payment.online.domain.model.aggregates.OnlinePaymentAttempt;
import com.edifika.payment.online.domain.model.commands.RegisterOnlinePaymentCommand;
import com.edifika.payment.online.domain.model.entities.PaymentTransaction;
import com.edifika.payment.online.domain.model.valueobjects.DepositAccountSnapshot;
import com.edifika.payment.online.domain.model.valueobjects.PaymentDeclineReason;
import com.edifika.payment.online.domain.model.valueobjects.PaymentMethod;
import com.edifika.payment.online.domain.exceptions.PaymentGatewayException;
import com.edifika.payment.online.interfaces.rest.OnlinePaymentController;
import com.edifika.payment.shared.domain.model.valueobjects.Money;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.exception.GlobalExceptionHandler;
import com.edifika.payment.support.TestSecurity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.HashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class OnlinePaymentControllerTest {
    private PaymentSaga saga;
    private MockMvc mvc;

    private static final String BODY = "{\"debtId\":15,\"paymentMethod\":\"CULQI\",\"culqiToken\":\"tkn_test_1\"}";

    @BeforeEach
    void setUp() {
        saga = mock(PaymentSaga.class);
        var queries = mock(OnlinePaymentQueryService.class);
        when(queries.receiptNumbers(any())).thenReturn(new HashMap<>());
        mvc = MockMvcBuilders.standaloneSetup(new OnlinePaymentController(saga, queries))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        TestSecurity.as(7L, "vecino@test.com", "OWNER");
    }

    @AfterEach
    void tearDown() { TestSecurity.clear(); }

    private static OnlinePaymentAttempt attempt() {
        var a = OnlinePaymentAttempt.start("key-1", 15L, 7L, 101L, 1L, Money.pen(new BigDecimal("250.00")), PaymentMethod.CULQI,
                new DepositAccountSnapshot("Banco Demo", "Junta Torre A", "****4011"));
        ReflectionTestUtils.setField(a, "id", 3L);
        return a;
    }

    @Test
    void missingIdempotencyKeyIs400AndNothingIsCharged() throws Exception {
        mvc.perform(post("/api/v1/payments/online").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Idempotency-Key")));
        verifyNoInteractions(saga);
    }

    @Test
    void debtOfAnotherUnitIs403() throws Exception {
        when(saga.register(any())).thenThrow(BusinessException.forbidden("No tienes acceso a este departamento"));
        mvc.perform(post("/api/v1/payments/online").header("Idempotency-Key", "key-1").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void cardDeclineIs201WithFriendlyMessage() throws Exception {
        var a = attempt();
        a.reject(PaymentDeclineReason.INSUFFICIENT_FUNDS, PaymentTransaction.failed("CULQI", "chr", PaymentDeclineReason.INSUFFICIENT_FUNDS, "merchant msg"));
        when(saga.register(any())).thenReturn(new PaymentSaga.Outcome(a, false));

        mvc.perform(post("/api/v1/payments/online").header("Idempotency-Key", "key-1").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.declineReason").value("INSUFFICIENT_FUNDS"))
                .andExpect(jsonPath("$.declineMessage").value("La tarjeta no tiene fondos suficientes."))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("merchant msg"))));
    }

    @Test
    void approvedIs201WithDepositAccountAndCard_replayIs200() throws Exception {
        var a = attempt();
        a.approve(55L, 66L, PaymentTransaction.success("CULQI", "chr_ok", "ok").recordCard("1111", "Visa"));
        when(saga.register(any())).thenReturn(new PaymentSaga.Outcome(a, false), new PaymentSaga.Outcome(a, true));

        mvc.perform(post("/api/v1/payments/online").header("Idempotency-Key", "key-1").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.amount").value(250.00))
                .andExpect(jsonPath("$.providerTransactionId").value("chr_ok"))
                .andExpect(jsonPath("$.cardLastFour").value("1111"))
                .andExpect(jsonPath("$.depositAccount.bankName").value("Banco Demo"))
                .andExpect(jsonPath("$.depositAccount.accountNumberMasked").value("****4011"));
        mvc.perform(post("/api/v1/payments/online").header("Idempotency-Key", "key-1").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true));
    }

    @Test
    void emailComesFromJwtSubjectAndAmountIsNeverReadFromClient() throws Exception {
        var a = attempt();
        a.reject(PaymentDeclineReason.GENERIC_DECLINE, null);
        when(saga.register(any())).thenReturn(new PaymentSaga.Outcome(a, false));
        mvc.perform(post("/api/v1/payments/online").header("Idempotency-Key", "key-1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"debtId\":15,\"paymentMethod\":\"CULQI\",\"culqiToken\":\"tkn\",\"amount\":1,\"email\":\"otro@x.com\"}"))
                .andExpect(status().isCreated());
        var cmd = ArgumentCaptor.forClass(RegisterOnlinePaymentCommand.class);
        verify(saga).register(cmd.capture());
        assertThat(cmd.getValue().payerEmail()).isEqualTo("vecino@test.com");
        assertThat(cmd.getValue().userId()).isEqualTo(7L);
        assertThat(cmd.getValue().feeId()).isEqualTo(15L);
    }

    @Test
    void verificationIs502() throws Exception {
        when(saga.register(any())).thenThrow(new PaymentGatewayException("El pago quedó en verificación; no lo intente de nuevo."));
        mvc.perform(post("/api/v1/payments/online").header("Idempotency-Key", "key-1").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadGateway());
    }

    @Test
    void conflictsAre409() throws Exception {
        when(saga.register(any())).thenThrow(new IllegalStateException("La Idempotency-Key ya se usó para otro pago"));
        mvc.perform(post("/api/v1/payments/online").header("Idempotency-Key", "key-1").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict());
    }

    @Test
    void unsupportedMethodIs400() throws Exception {
        mvc.perform(post("/api/v1/payments/online").header("Idempotency-Key", "key-1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"debtId\":15,\"paymentMethod\":\"CASH\",\"culqiToken\":\"tkn\"}"))
                .andExpect(status().isBadRequest());
    }
}
