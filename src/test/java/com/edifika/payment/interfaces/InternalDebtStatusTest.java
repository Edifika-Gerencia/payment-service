package com.edifika.payment.interfaces;

import com.edifika.payment.application.FeeService;
import com.edifika.payment.domain.Fee;
import com.edifika.payment.infrastructure.FeeRepository;
import com.edifika.payment.online.infrastructure.persistence.jpa.repositories.OnlinePaymentAttemptRepository;
import com.edifika.payment.shared.client.NotificationClient;
import com.edifika.payment.shared.client.ResidentialClient;
import com.edifika.payment.shared.exception.GlobalExceptionHandler;
import com.edifika.payment.shared.security.Access;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class InternalDebtStatusTest {
    private static final String KEY = "clave-interna-de-prueba";
    private final List<Fee> unitFees = new ArrayList<>();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var fees = mock(FeeRepository.class);
        when(fees.findByUnitId(101L)).thenReturn(unitFees);
        var service = new FeeService(fees, mock(ResidentialClient.class), mock(Access.class), mock(NotificationClient.class),
                mock(OnlinePaymentAttemptRepository.class));
        mvc = MockMvcBuilders.standaloneSetup(new InternalController(service, KEY)).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    private void fee(String type, String amount, String paid, LocalDate due, String status) {
        var f = new Fee();
        f.setUnitId(101L);
        f.setType(type);
        f.setAmount(new BigDecimal(amount));
        f.setPaidAmount(new BigDecimal(paid));
        f.setDueDate(due);
        f.setStatus(status);
        unitFees.add(f);
    }

    @Test
    void overdueFeesCountAsDebt() throws Exception {
        LocalDate yesterday = LocalDate.now().minusDays(1);
        fee("MAINTENANCE", "250.00", "0", yesterday, "PENDING");
        fee("WATER", "80.00", "30.00", yesterday, "PARTIAL");
        fee("MAINTENANCE", "250.00", "0", LocalDate.now(), "PENDING");          // vence hoy: aun no vencida
        fee("EXTRAORDINARY", "100.00", "100.00", yesterday, "PAID");
        fee("OTHER", "40.00", "0", yesterday, "CANCELLED");
        mvc.perform(get("/api/v1/payments/internal/units/101/debt-status").header("X-Service-Key", KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasDebt").value(true))
                .andExpect(jsonPath("$.overdueAmount").value(300.00))
                .andExpect(jsonPath("$.overdueFeesCount").value(2));
    }

    @Test
    void overdueReservationFeeWithBalanceIsDebt() throws Exception {
        // misma regla que "Vencida" en la web: las cuotas de reservas vencidas tambien cuentan
        fee("RESERVATION", "60.00", "0", LocalDate.now().minusDays(5), "PENDING");
        mvc.perform(get("/api/v1/payments/internal/units/101/debt-status").header("X-Service-Key", KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasDebt").value(true))
                .andExpect(jsonPath("$.overdueAmount").value(60.00))
                .andExpect(jsonPath("$.overdueFeesCount").value(1));
    }

    @Test
    void reservationFeeNotYetDueIsNotDebt() throws Exception {
        fee("RESERVATION", "60.00", "0", LocalDate.now().plusDays(3), "PENDING");
        fee("RESERVATION", "40.00", "40.00", LocalDate.now().minusDays(3), "PAID");
        mvc.perform(get("/api/v1/payments/internal/units/101/debt-status").header("X-Service-Key", KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasDebt").value(false))
                .andExpect(jsonPath("$.overdueFeesCount").value(0));
    }

    @Test
    void wrongOrMissingServiceKeyIs401() throws Exception {
        mvc.perform(get("/api/v1/payments/internal/units/101/debt-status").header("X-Service-Key", "otra"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/payments/internal/units/101/debt-status")).andExpect(status().isUnauthorized());
    }
}
