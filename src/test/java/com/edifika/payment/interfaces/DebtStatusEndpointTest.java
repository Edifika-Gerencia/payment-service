package com.edifika.payment.interfaces;

import com.edifika.payment.application.FeeService;
import com.edifika.payment.domain.Fee;
import com.edifika.payment.infrastructure.FeeRepository;
import com.edifika.payment.online.infrastructure.persistence.jpa.repositories.OnlinePaymentAttemptRepository;
import com.edifika.payment.shared.client.NotificationClient;
import com.edifika.payment.shared.client.ResidentialClient;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** GET /api/v1/payments/debt-status/units/{unitId} (JWT): la app consulta antes de abrir el formulario de reserva. */
class DebtStatusEndpointTest {
    private Access access;
    private FeeService service;

    @BeforeEach
    void setUp() {
        var fees = mock(FeeRepository.class);
        access = mock(Access.class);
        var f = new Fee();
        f.setUnitId(101L);
        f.setType("MAINTENANCE");
        f.setAmount(new BigDecimal("425.00"));
        f.setPaidAmount(BigDecimal.ZERO);
        f.setDueDate(LocalDate.now().minusDays(10));
        f.setStatus("PENDING");
        when(fees.findByUnitId(101L)).thenReturn(List.of(f));
        service = new FeeService(fees, mock(ResidentialClient.class), access, mock(NotificationClient.class),
                mock(OnlinePaymentAttemptRepository.class));
    }

    @Test
    void residentOfTheUnitSeesItsDebt() {
        var s = service.debtStatusFor(101L);
        verify(access).assertUnit(101L);
        assertThat(s.hasDebt()).isTrue();
        assertThat(s.overdueAmount()).isEqualByComparingTo("425.00");
    }

    @Test
    void otherUnitIs403() {
        doThrow(BusinessException.forbidden("No tienes acceso a este departamento")).when(access).assertUnit(202L);
        assertThatThrownBy(() -> service.debtStatusFor(202L))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(403));
    }
}
