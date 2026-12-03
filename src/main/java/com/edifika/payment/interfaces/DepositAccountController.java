package com.edifika.payment.interfaces;

import com.edifika.payment.application.DepositAccountService;
import com.edifika.payment.interfaces.Dtos.DepositAccountRequest;
import com.edifika.payment.interfaces.Dtos.DepositAccountView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/payments/deposit-accounts/buildings/{buildingId:\\d+}")
@Tag(name = "Cuenta de depósito", description = "Cuenta bancaria referencial (demo) del edificio")
public class DepositAccountController {
    private final DepositAccountService service;

    public DepositAccountController(DepositAccountService service) { this.service = service; }

    @GetMapping
    @Operation(summary = "Cuenta de deposito del edificio", description = "ADMIN del edificio: numero completo. Residente del edificio: enmascarado (****1234).")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "OK"), @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "No es del edificio"), @ApiResponse(responseCode = "404", description = "Sin cuenta configurada")})
    public DepositAccountView get(@PathVariable Long buildingId) { return service.get(buildingId); }

    @PutMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Configurar la cuenta de deposito del edificio (ADMIN del edificio)")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "Guardada"), @ApiResponse(responseCode = "400", description = "Datos invalidos"),
            @ApiResponse(responseCode = "401", description = "No autenticado"), @ApiResponse(responseCode = "403", description = "No es ADMIN del edificio")})
    public DepositAccountView put(@PathVariable Long buildingId, @Valid @RequestBody DepositAccountRequest r) { return service.put(buildingId, r); }
}
