package com.edifika.payment.infrastructure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Las cuotas normales siguen siendo unicas por (departamento, periodo, tipo), pero un departamento puede tener
 * varias reservas en el mismo mes. Se reemplaza la restriccion unica por indices parciales (idempotente).
 */
@Component
@Order(0)
public class FeeIndexMigration implements ApplicationRunner {
    private static final Logger LOG = LoggerFactory.getLogger(FeeIndexMigration.class);
    private final JdbcTemplate jdbc;

    public FeeIndexMigration(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public void run(ApplicationArguments args) {
        try {
            jdbc.execute("ALTER TABLE fees DROP CONSTRAINT IF EXISTS uk_fee_unit_period_type");
            jdbc.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_fee_unit_period_type_std ON fees (unit_id, period, fee_type) WHERE reference_id IS NULL");
            jdbc.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_fee_reference ON fees (fee_type, reference_id) WHERE reference_id IS NOT NULL");
        } catch (Exception e) {
            LOG.error("No se pudieron crear los indices de cuotas: {}", e.getMessage());
            throw e;
        }
    }
}
