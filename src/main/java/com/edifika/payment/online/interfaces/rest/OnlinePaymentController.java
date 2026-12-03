package com.edifika.payment.online.interfaces.rest;

import com.edifika.payment.online.application.internal.queryservices.OnlinePaymentQueryService;
import com.edifika.payment.online.application.internal.sagas.PaymentSaga;
import com.edifika.payment.online.domain.model.aggregates.OnlinePaymentAttempt;
import com.edifika.payment.online.domain.model.commands.ConfirmOnlinePaymentCommand;
import com.edifika.payment.online.domain.model.commands.RegisterOnlinePaymentCommand;
import com.edifika.payment.online.domain.model.valueobjects.PaymentMethod;
import com.edifika.payment.online.interfaces.rest.resources.ConfirmOnlinePaymentResource;
import com.edifika.payment.online.interfaces.rest.resources.CreateOnlinePaymentResource;
import com.edifika.payment.online.interfaces.rest.resources.OnlinePaymentResource;
import com.edifika.payment.online.interfaces.rest.transform.OnlinePaymentResourceAssembler;
import com.edifika.payment.shared.domain.model.valueobjects.Email;
import com.edifika.payment.shared.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Pagos en linea (tarjeta via Culqi). Devuelven el intento de pago; los pagos aprobados aparecen ademas en /payments. */
@RestController
@RequestMapping("/api/v1/payments/online")
@Tag(name = "Pagos en línea", description = "Pago de cuotas con tarjeta (Culqi)")
public class OnlinePaymentController {
    public static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    private final PaymentSaga saga;
    private final OnlinePaymentQueryService queries;

    public OnlinePaymentController(PaymentSaga saga, OnlinePaymentQueryService queries) {
        this.saga = saga;
        this.queries = queries;
    }

    @PostMapping
    @Operation(summary = "Pagar una cuota con tarjeta",
            description = "El monto es el saldo de la cuota en BD. Un rechazo de tarjeta responde 201 con status=REJECTED y declineMessage. "
                    + "Repetir la misma Idempotency-Key devuelve el mismo intento (200) sin volver a cobrar.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Intento creado (APPROVED o REJECTED)"),
            @ApiResponse(responseCode = "200", description = "Reintento con la misma Idempotency-Key: se devuelve el intento original"),
            @ApiResponse(responseCode = "400", description = "Falta Idempotency-Key, token, email o datos invalidos"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "La cuota no es de un departamento del usuario"),
            @ApiResponse(responseCode = "404", description = "La cuota no existe"),
            @ApiResponse(responseCode = "409", description = "Cuota pagada/anulada, pago en curso, Idempotency-Key usada en otro pago o edificio sin cuenta de deposito"),
            @ApiResponse(responseCode = "502", description = "La pasarela no respondio; si el resultado es incierto el pago queda en verificacion")})
    public ResponseEntity<OnlinePaymentResource> pay(
            @Parameter(description = "UUID unico por intento de pago (maximo 100 caracteres)", required = true)
            @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String idempotencyKey,
            @RequestBody CreateOnlinePaymentResource body) {
        if (body == null) throw new IllegalArgumentException("El cuerpo de la solicitud es obligatorio");
        var cmd = new RegisterOnlinePaymentCommand(body.debtId(), CurrentUser.id(),
                PaymentMethod.fromValue(body.paymentMethod() == null ? "CULQI" : body.paymentMethod()),
                idempotencyKey, body.culqiToken(), payerEmail(body.email()));
        var outcome = saga.register(cmd);
        var resource = toResource(outcome.attempt(), outcome.replayed());
        return ResponseEntity.status(outcome.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(resource);
    }

    @GetMapping("/{paymentId:\\d+}")
    @Operation(summary = "Detalle de un pago en linea (dueño o ADMIN del edificio)")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "OK"), @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "No es tuyo"), @ApiResponse(responseCode = "404", description = "No existe")})
    public OnlinePaymentResource get(@PathVariable Long paymentId) {
        return toResource(queries.get(paymentId), false);
    }

    @GetMapping("/pending-review")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Pagos en curso o en verificacion de mis edificios (ADMIN)")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "OK"), @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Solo ADMIN")})
    public List<OnlinePaymentResource> pendingReview() {
        return toResources(queries.pendingReview());
    }

    @PutMapping("/{paymentId:\\d+}/confirm")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Aprobar manualmente un pago en verificacion (ADMIN)",
            description = "Registra el pago en la cuota y emite el recibo. Usar solo tras verificar el cargo en el panel de Culqi.")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "Aprobado"), @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Solo ADMIN del edificio"), @ApiResponse(responseCode = "404", description = "No existe"),
            @ApiResponse(responseCode = "409", description = "Ya fue aprobado/rechazado o la cuota ya no admite el pago")})
    public OnlinePaymentResource confirm(@PathVariable Long paymentId, @RequestBody(required = false) ConfirmOnlinePaymentResource body) {
        return decide(paymentId, true, body);
    }

    @PutMapping("/{paymentId:\\d+}/reject")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Rechazar un pago en verificacion (ADMIN). La cuota queda libre para pagar de nuevo.")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "Rechazado"), @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Solo ADMIN del edificio"), @ApiResponse(responseCode = "404", description = "No existe"),
            @ApiResponse(responseCode = "409", description = "Ya fue aprobado/rechazado")})
    public OnlinePaymentResource reject(@PathVariable Long paymentId, @RequestBody(required = false) ConfirmOnlinePaymentResource body) {
        return decide(paymentId, false, body);
    }

    @GetMapping("/user/{userId:\\d+}")
    @Operation(summary = "Pagos en linea de un usuario (el mismo usuario o ADMIN)")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "OK"), @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Otro usuario")})
    public List<OnlinePaymentResource> byUser(@PathVariable Long userId) {
        return toResources(queries.byUser(userId, null));
    }

    @GetMapping("/user/{userId:\\d+}/year/{year:\\d{4}}")
    @Operation(summary = "Pagos en linea de un usuario en un año (el mismo usuario o ADMIN)")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "OK"), @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Otro usuario")})
    public List<OnlinePaymentResource> byUserAndYear(@PathVariable Long userId, @PathVariable Integer year) {
        return toResources(queries.byUser(userId, year));
    }

    private OnlinePaymentResource decide(Long id, boolean approve, ConfirmOnlinePaymentResource body) {
        var cmd = new ConfirmOnlinePaymentCommand(id, approve, body == null ? null : body.provider(),
                body == null ? null : body.providerTransactionId(), body == null ? null : body.responseMessage());
        return toResource(saga.confirmManually(cmd), false);
    }

    /** IAM pone el email del usuario en el "sub" del JWT; el body solo se usa si el token no lo trae. */
    private static String payerEmail(String fromBody) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        String sub = auth == null ? null : auth.getName();
        return Email.isValid(sub) ? sub : fromBody;
    }

    private OnlinePaymentResource toResource(OnlinePaymentAttempt a, boolean replayed) {
        return OnlinePaymentResourceAssembler.toResource(a, queries.receiptNumbers(List.of(a)).get(a.getReceiptId()), replayed);
    }

    private List<OnlinePaymentResource> toResources(List<OnlinePaymentAttempt> list) {
        var numbers = queries.receiptNumbers(list);
        return list.stream().map(a -> OnlinePaymentResourceAssembler.toResource(a, numbers.get(a.getReceiptId()), false)).toList();
    }
}
