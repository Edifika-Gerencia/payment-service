package com.edifika.payment.application;

import com.edifika.payment.domain.*;
import com.edifika.payment.infrastructure.*;
import com.edifika.payment.interfaces.Dtos.*;
import com.edifika.payment.shared.client.ResidentialClient;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import com.edifika.payment.shared.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Service
@Transactional
public class WaterService {

    private final WaterTariffRepository tariffs;
    private final WaterReadingRepository readings;
    private final FeeRepository fees;
    private final ResidentialClient residential;
    private final Access access;

    public WaterService(WaterTariffRepository tariffs, WaterReadingRepository readings, FeeRepository fees,
                        ResidentialClient residential, Access access) {
        this.tariffs = tariffs;
        this.readings = readings;
        this.fees = fees;
        this.residential = residential;
        this.access = access;
    }

    public WaterTariff saveTariff(TariffRequest r) {
        access.assertBuilding(r.buildingId());
        var t = tariffs.findByBuildingId(r.buildingId()).orElseGet(WaterTariff::new);
        t.setBuildingId(r.buildingId());
        t.setPricePerM3(r.pricePerM3());
        t.setFixedCharge(r.fixedCharge());
        return tariffs.save(t);
    }

    @Transactional(readOnly = true)
    public Optional<WaterTariff> tariff(Long buildingId) {
        access.assertBuilding(buildingId);
        return tariffs.findByBuildingId(buildingId);
    }

    /** Lectura anterior sugerida: la lectura actual del ultimo periodo registrado del departamento. */
    @Transactional(readOnly = true)
    public BigDecimal lastReading(Long unitId) {
        access.assertUnit(unitId);
        return readings.findByUnitIdOrderByPeriodDesc(unitId).stream().findFirst()
                .map(WaterReading::getCurrentReading).orElse(null);
    }

    /**
     * Registra una lectura: consumo = lectura actual - lectura anterior; importe = consumo * tarifa + cargo fijo.
     * Genera automaticamente la cuota de agua del periodo.
     */
    public WaterReading register(ReadingRequest r) {
        access.assertUnit(r.unitId());
        var unit = residential.allUnits().stream().filter(u -> u.idUnit().equals(r.unitId())).findFirst()
                .orElseThrow(() -> BusinessException.notFound("Departamento no encontrado"));
        var tariff = tariffs.findByBuildingId(unit.idBuilding())
                .orElseThrow(() -> new BusinessException("Configura primero la tarifa de agua del edificio"));
        if (readings.existsByUnitIdAndPeriod(r.unitId(), r.period()))
            throw BusinessException.conflict("Ya existe una lectura del periodo " + r.period() + " para este departamento");
        if (YearMonth.parse(r.period()).isAfter(YearMonth.now()))
            throw new BusinessException("No se puede registrar una lectura de un periodo futuro");

        var history = readings.findByUnitIdOrderByPeriodDesc(r.unitId());
        // la lectura anterior sale del ultimo periodo anterior registrado
        var prev = history.stream().filter(x -> x.getPeriod().compareTo(r.period()) < 0).findFirst();
        BigDecimal previous;
        if (prev.isPresent()) previous = prev.get().getCurrentReading();
        else if (r.previousReading() != null) previous = r.previousReading();
        else previous = BigDecimal.ZERO;
        if (history.stream().anyMatch(x -> x.getPeriod().compareTo(r.period()) > 0))
            throw new BusinessException("Ya hay lecturas de periodos posteriores; no se pueden insertar lecturas intermedias");
        if (r.currentReading().compareTo(previous) < 0)
            throw new BusinessException("La lectura actual (" + r.currentReading() + ") no puede ser menor que la anterior (" + previous + ")");

        var consumption = r.currentReading().subtract(previous).setScale(3, RoundingMode.HALF_UP);
        var amount = consumption.multiply(tariff.getPricePerM3()).add(tariff.getFixedCharge()).setScale(2, RoundingMode.HALF_UP);

        var w = new WaterReading();
        w.setBuildingId(unit.idBuilding());
        w.setUnitId(r.unitId());
        w.setPeriod(r.period());
        w.setPreviousReading(previous);
        w.setCurrentReading(r.currentReading());
        w.setConsumption(consumption);
        w.setPricePerM3(tariff.getPricePerM3());
        w.setAmount(amount);
        w.setReadingDate(r.readingDate() == null ? LocalDate.now() : r.readingDate());
        w = readings.save(w);

        if (amount.signum() > 0 && !fees.existsByUnitIdAndPeriodAndType(r.unitId(), r.period(), "WATER")) {
            var f = new Fee();
            f.setBuildingId(unit.idBuilding());
            f.setUnitId(r.unitId());
            f.setPeriod(r.period());
            f.setType("WATER");
            f.setDescription("Consumo de agua " + r.period() + " (" + consumption.stripTrailingZeros().toPlainString() + " m3)");
            f.setAmount(amount);
            f.setDueDate(r.dueDate() != null ? r.dueDate() : YearMonth.parse(r.period()).plusMonths(1).atDay(15));
            f = fees.save(f);
            w.setFeeId(f.getId());
            w = readings.save(w);
        }
        return w;
    }

    @Transactional(readOnly = true)
    public List<WaterReading> list(Long buildingId, Long unitId) {
        var mine = access.myUnitIds();
        List<WaterReading> base = mine.isEmpty() ? List.of() : readings.findByUnitIdInOrderByPeriodDesc(mine);
        if (unitId != null) base = base.stream().filter(x -> x.getUnitId().equals(unitId)).toList();
        return base.stream().filter(x -> buildingId == null || x.getBuildingId().equals(buildingId))
                .sorted(Comparator.comparing(WaterReading::getPeriod).reversed().thenComparing(WaterReading::getUnitId)).toList();
    }
}
