package com.edifika.payment.interfaces;

import com.edifika.payment.application.*;
import com.edifika.payment.domain.*;
import com.edifika.payment.interfaces.Dtos.*;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/v1/payments/water")
public class WaterController {
    private final WaterService service;
    public WaterController(WaterService service) { this.service = service; }

    @GetMapping("/tariffs/{buildingId}")
    public ResponseEntity<WaterTariff> tariff(@PathVariable Long buildingId) {
        return service.tariff(buildingId).map(ResponseEntity::ok).orElse(ResponseEntity.noContent().build());
    }

    @PutMapping("/tariffs")
    @PreAuthorize("hasRole('ADMIN')")
    public WaterTariff saveTariff(@Valid @RequestBody TariffRequest r) { return service.saveTariff(r); }

    @GetMapping("/readings")
    public List<WaterReading> readings(@RequestParam(required = false) Long buildingId, @RequestParam(required = false) Long unitId) {
        return service.list(buildingId, unitId);
    }

    @GetMapping("/readings/last")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> last(@RequestParam Long unitId) {
        Map<String, Object> m = new HashMap<>();
        m.put("previousReading", service.lastReading(unitId));
        return m;
    }

    @PostMapping("/readings")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public WaterReading register(@Valid @RequestBody ReadingRequest r) { return service.register(r); }
}
