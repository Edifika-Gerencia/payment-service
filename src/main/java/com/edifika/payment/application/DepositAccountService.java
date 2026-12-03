package com.edifika.payment.application;

import com.edifika.payment.domain.BuildingDepositAccount;
import com.edifika.payment.infrastructure.BuildingDepositAccountRepository;
import com.edifika.payment.interfaces.Dtos.DepositAccountRequest;
import com.edifika.payment.interfaces.Dtos.DepositAccountView;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import com.edifika.payment.shared.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** Cuenta de deposito referencial (demo) por edificio. ADMIN del edificio la edita; residentes la ven enmascarada. */
@Service
@Transactional
public class DepositAccountService {
    private final BuildingDepositAccountRepository accounts;
    private final Access access;

    public DepositAccountService(BuildingDepositAccountRepository accounts, Access access) {
        this.accounts = accounts;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public DepositAccountView get(Long buildingId) {
        access.assertBuilding(buildingId);   // ADMIN: sus edificios; residente: edificio donde vive
        var a = accounts.findByBuildingId(buildingId)
                .orElseThrow(() -> BusinessException.notFound("El edificio no tiene cuenta de depósito configurada"));
        return view(a, !CurrentUser.isAdmin());
    }

    public DepositAccountView put(Long buildingId, DepositAccountRequest r) {
        if (!CurrentUser.isAdmin()) throw BusinessException.forbidden("Solo el administrador del edificio puede configurar la cuenta");
        access.assertBuilding(buildingId);
        var a = accounts.findByBuildingId(buildingId).orElseGet(() -> {
            var n = new BuildingDepositAccount();
            n.setBuildingId(buildingId);
            return n;
        });
        a.setBankName(r.bankName().trim());
        a.setAccountHolder(r.accountHolder().trim());
        a.setAccountNumber(r.accountNumber().trim());
        a.setCci(r.cci() == null || r.cci().isBlank() ? null : r.cci().trim());
        a.setCurrency(r.currency() == null || r.currency().isBlank() ? "PEN" : r.currency());
        a.setUpdatedAt(LocalDateTime.now());
        return view(accounts.save(a), false);
    }

    public static DepositAccountView view(BuildingDepositAccount a, boolean masked) {
        return new DepositAccountView(a.getBuildingId(), a.getBankName(), a.getAccountHolder(),
                masked ? a.getAccountNumberMasked() : a.getAccountNumber(), a.getAccountNumberMasked(),
                masked ? BuildingDepositAccount.mask(a.getCci()) : a.getCci(), a.getCurrency(), masked, a.getUpdatedAt(), true);
    }
}
