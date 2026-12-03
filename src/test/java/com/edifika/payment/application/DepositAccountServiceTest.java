package com.edifika.payment.application;

import com.edifika.payment.domain.BuildingDepositAccount;
import com.edifika.payment.infrastructure.BuildingDepositAccountRepository;
import com.edifika.payment.interfaces.Dtos.DepositAccountRequest;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import com.edifika.payment.support.TestSecurity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DepositAccountServiceTest {
    private BuildingDepositAccountRepository repo;
    private Access access;
    private DepositAccountService service;

    @BeforeEach
    void setUp() {
        repo = mock(BuildingDepositAccountRepository.class);
        access = mock(Access.class);
        service = new DepositAccountService(repo, access);
        var a = new BuildingDepositAccount();
        a.setBuildingId(1L);
        a.setBankName("Banco Demo");
        a.setAccountHolder("Junta de Propietarios Torre A");
        a.setAccountNumber("191-0001234-0-11");
        a.setCci("00219100012340110011");
        when(repo.findByBuildingId(1L)).thenReturn(Optional.of(a));
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        // edificio 2: el usuario no pertenece
        doThrow(BusinessException.forbidden("No tienes acceso a este edificio")).when(access).assertBuilding(2L);
    }

    @AfterEach
    void tearDown() { TestSecurity.clear(); }

    @Test
    void residentSeesMaskedNumber() {
        TestSecurity.as(7L, "vecino@test.com", "OWNER");
        var v = service.get(1L);
        assertThat(v.accountNumber()).isEqualTo("****4011");
        assertThat(v.cci()).isEqualTo("****0011");
        assertThat(v.masked()).isTrue();
        assertThat(v.accountHolder()).isEqualTo("Junta de Propietarios Torre A");
        assertThat(v.referential()).isTrue();
    }

    @Test
    void adminSeesFullNumber() {
        TestSecurity.as(1L, "admin@test.com", "ADMIN");
        var v = service.get(1L);
        assertThat(v.accountNumber()).isEqualTo("191-0001234-0-11");
        assertThat(v.accountNumberMasked()).isEqualTo("****4011");
        assertThat(v.masked()).isFalse();
    }

    @Test
    void residentOfAnotherBuildingIs403() {
        TestSecurity.as(7L, "vecino@test.com", "TENANT");
        assertThatThrownBy(() -> service.get(2L))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(403));
    }

    @Test
    void buildingWithoutAccountIs404() {
        TestSecurity.as(1L, "admin@test.com", "ADMIN");
        when(repo.findByBuildingId(3L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.get(3L))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(404));
    }

    @Test
    void onlyAdminOfTheBuildingCanSaveIt() {
        var req = new DepositAccountRequest("Banco Demo", "Junta Torre C", "300-0009999-0-33", null, "PEN");
        TestSecurity.as(7L, "vecino@test.com", "OWNER");
        assertThatThrownBy(() -> service.put(3L, req)).isInstanceOf(BusinessException.class);
        TestSecurity.as(1L, "admin@test.com", "ADMIN");
        assertThatThrownBy(() -> service.put(2L, req)).isInstanceOf(BusinessException.class);
        when(repo.findByBuildingId(3L)).thenReturn(Optional.empty());
        var saved = service.put(3L, req);
        assertThat(saved.buildingId()).isEqualTo(3L);
        assertThat(saved.accountNumber()).isEqualTo("300-0009999-0-33");
    }
}
