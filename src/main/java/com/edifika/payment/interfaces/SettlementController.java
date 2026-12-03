package com.edifika.payment.interfaces;

import com.edifika.payment.application.SettlementService;
import com.edifika.payment.interfaces.Dtos.SettlementMatchRequest;
import com.edifika.payment.interfaces.Dtos.SettlementRequest;
import com.edifika.payment.interfaces.Dtos.SettlementView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/payments/bank/culqi-settlements")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Liquidaciones Culqi", description = "Liquidaciones (simuladas) de pagos con tarjeta y su conciliacion bancaria")
public class SettlementController {
    private final SettlementService service;

    public SettlementController(SettlementService service) { this.service = service; }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Registrar una liquidacion de Culqi (montos del reporte de Culqi)")
    @ApiResponses({@ApiResponse(responseCode = "201", description = "Creada"),
            @ApiResponse(responseCode = "400", description = "Bruto distinto a la suma de pagos o neto distinto a bruto - comision - IGV"),
            @ApiResponse(responseCode = "401", description = "No autenticado"), @ApiResponse(responseCode = "403", description = "No es ADMIN del edificio"),
            @ApiResponse(responseCode = "404", description = "Algun pago no existe"),
            @ApiResponse(responseCode = "409", description = "Pago de otro edificio, no CULQI o ya liquidado")})
    public SettlementView create(@Valid @RequestBody SettlementRequest r) { return service.create(r); }

    @GetMapping
    @Operation(summary = "Liquidaciones de un edificio")
    public List<SettlementView> list(@RequestParam Long buildingId) { return service.list(buildingId); }

    @PutMapping("/{id}/match")
    @Operation(summary = "Conciliar la liquidacion con el abono neto del banco; registra la comision como gasto")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "Conciliada"),
            @ApiResponse(responseCode = "400", description = "El abono no es igual al neto"),
            @ApiResponse(responseCode = "401", description = "No autenticado"), @ApiResponse(responseCode = "403", description = "No es ADMIN del edificio"),
            @ApiResponse(responseCode = "404", description = "No existe"),
            @ApiResponse(responseCode = "409", description = "Ya conciliada, abono ya conciliado o de otro edificio")})
    public SettlementView match(@PathVariable Long id, @Valid @RequestBody SettlementMatchRequest r) { return service.match(id, r.movementId()); }
}
