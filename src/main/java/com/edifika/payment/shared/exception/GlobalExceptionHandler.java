package com.edifika.payment.shared.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import com.edifika.payment.online.domain.exceptions.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Map<String, Object>> business(BusinessException e) {
        return ResponseEntity.status(e.getStatus()).body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> validation(MethodArgumentNotValidException e) {
        var msg = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + f.getDefaultMessage()).collect(Collectors.joining("; "));
        return ResponseEntity.badRequest().body(Map.of("message", msg));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> denied(AccessDeniedException e) {
        return ResponseEntity.status(403).body(Map.of("message", "No tienes permiso para esta operacion"));
    }

    @ExceptionHandler({org.springframework.http.converter.HttpMessageNotReadableException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class})
    public ResponseEntity<Map<String, Object>> badRequest(Exception e) {
        return ResponseEntity.badRequest().body(Map.of("message", "Solicitud invalida: " + e.getMessage()));
    }

    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> integrity(Exception e) {
        LOG.warn("Violacion de integridad", e);
        return ResponseEntity.status(409).body(Map.of("message", "El registro ya existe o viola una restriccion de datos"));
    }

    // ---- Pagos en linea ----
    @ExceptionHandler({DebtNotFoundException.class, PaymentNotFoundException.class})
    public ResponseEntity<Map<String, Object>> notFound(RuntimeException e) {
        return ResponseEntity.status(404).body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler({DebtAlreadyPaidException.class, PaymentAlreadyInProgressException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, Object>> conflict(RuntimeException e) {
        return ResponseEntity.status(409).body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> illegalArgument(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<Map<String, Object>> missingHeader(MissingRequestHeaderException e) {
        return ResponseEntity.badRequest().body(Map.of("message", "Falta el header " + e.getHeaderName()));
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Map<String, Object>> unauthorized(AuthenticationException e) {
        return ResponseEntity.status(401).body(Map.of("message", "No autorizado"));
    }

    /** 502: la pasarela fallo. El mensaje es para el usuario; el detalle tecnico solo va al log. */
    @ExceptionHandler(PaymentGatewayException.class)
    public ResponseEntity<Map<String, Object>> gateway(PaymentGatewayException e) {
        LOG.warn("Error de pasarela de pagos (outcomeUnknown={}): {}", e.isOutcomeUnknown(), e.getMessage());
        return ResponseEntity.status(502).body(Map.of("message", e.getMessage(), "outcomeUnknown", e.isOutcomeUnknown()));
    }

    /** 503: un servicio externo (p. ej. Residential) no responde. */
    @ExceptionHandler(ResourceAccessException.class)
    public ResponseEntity<Map<String, Object>> unavailable(ResourceAccessException e) {
        LOG.error("Servicio externo no disponible: {}", e.getMessage());
        return ResponseEntity.status(503).body(Map.of("message", "Servicio no disponible temporalmente. Intente más tarde."));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> generic(Exception e) {
        LOG.error("Error no controlado", e);
        return ResponseEntity.status(500).body(Map.of("message", "Error interno del servidor"));
    }
}
