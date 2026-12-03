package com.edifika.payment.infrastructure;

import com.edifika.payment.domain.BuildingDepositAccount;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;

/** Solo perfil "local": cuentas referenciales de ejemplo para los edificios de prueba (no sobreescribe las existentes). */
@Component
@Profile("local")
@ConditionalOnProperty(name = "demo.deposit-accounts.enabled", havingValue = "true")
public class DemoDepositAccountSeeder implements ApplicationRunner {
    private static final Logger LOG = LoggerFactory.getLogger(DemoDepositAccountSeeder.class);
    private final BuildingDepositAccountRepository accounts;
    private final List<Long> buildingIds;

    public DemoDepositAccountSeeder(BuildingDepositAccountRepository accounts,
                                    @Value("${demo.deposit-accounts.building-ids:}") List<Long> buildingIds) {
        this.accounts = accounts;
        this.buildingIds = buildingIds;
    }

    @Override
    public void run(ApplicationArguments args) {
        for (Long id : buildingIds) {
            if (id == null || accounts.findByBuildingId(id).isPresent()) continue;
            var a = new BuildingDepositAccount();
            a.setBuildingId(id);
            a.setBankName("Banco Demo");
            a.setAccountHolder("Junta de Propietarios Edificio " + id);
            a.setAccountNumber(String.format("191-%07d-0-%02d", 1000 + id, id % 100));
            a.setCci(String.format("002191%012d%02d", 1000 + id, id % 100));
            a.setCurrency("PEN");
            accounts.save(a);
            LOG.info("Cuenta de deposito REFERENCIAL de ejemplo creada para el edificio {}", id);
        }
    }
}
