package com.edifika.payment.online.interfaces.rest;

import com.edifika.payment.application.FeeService;
import com.edifika.payment.interfaces.Dtos.DebtRequest;
import com.edifika.payment.interfaces.Dtos.FeeView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** "Deudas" = cuotas (tabla fees). Alias de lectura/creacion usado por el flujo de pago en linea. */
@RestController
@RequestMapping("/api/v1/payments/debts")
@Tag(name = "Deudas", description = "Cuotas pendientes de un departamento (alias de /fees)")
public class DebtController {
    private final FeeService fees;

    public DebtController(FeeService fees) { this.fees = fees; }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Crear una cuota para un departamento (ADMIN)")
    @ApiResponses({@ApiResponse(responseCode = "201", description = "Creada"), @ApiResponse(responseCode = "400", description = "Datos invalidos"),
            @ApiResponse(responseCode = "401", description = "No autenticado"), @ApiResponse(responseCode = "403", description = "No es ADMIN del edificio"),
            @ApiResponse(responseCode = "409", description = "Ya existe una cuota de ese tipo y periodo")})
    public FeeView create(@Valid @RequestBody DebtRequest r) { return fees.view(fees.createDebt(r)); }

    @GetMapping("/{debtId:[0-9]+}")
    @Operation(summary = "Detalle de una cuota (residente del departamento o ADMIN)")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "OK"), @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Sin acceso"), @ApiResponse(responseCode = "404", description = "No existe")})
    public FeeView get(@PathVariable Long debtId) { return fees.get(debtId); }

    @GetMapping("/unit/{unitId:[0-9]+}")
    @Operation(summary = "Cuotas de un departamento (residente del departamento o ADMIN)")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "OK"), @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Sin acceso")})
    public List<FeeView> byUnit(@PathVariable Long unitId) { return fees.list(null, unitId, null, null); }
}
