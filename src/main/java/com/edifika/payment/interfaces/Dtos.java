package com.edifika.payment.interfaces;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class Dtos {
    private Dtos() {}

    public static final String PERIOD_RE = "^\\d{4}-(0[1-9]|1[0-2])$";

    // ---- Cuotas ----
    public record GenerateFeesRequest(
            @NotNull Long buildingId,
            @NotNull @Pattern(regexp = PERIOD_RE, message = "formato YYYY-MM") String period,
            @NotNull @Pattern(regexp = "MAINTENANCE|EXTRAORDINARY|OTHER", message = "tipo invalido") String type,
            @Size(max = 200) String description,
            @NotNull @Pattern(regexp = "FIXED|PARTICIPATION", message = "FIXED o PARTICIPATION") String mode,
            @NotNull @DecimalMin(value = "0.01", message = "debe ser mayor que 0") BigDecimal amount,
            @NotNull LocalDate dueDate) {}

    /** Cuota individual ("deuda") creada por el ADMIN para un departamento. */
    public record DebtRequest(
            @NotNull Long buildingId,
            @NotNull Long unitId,
            @NotNull @Pattern(regexp = PERIOD_RE, message = "formato YYYY-MM") String period,
            @NotNull @Pattern(regexp = "MAINTENANCE|EXTRAORDINARY|OTHER", message = "tipo invalido") String type,
            @Size(max = 200) String description,
            @NotNull @DecimalMin(value = "0.01", message = "debe ser mayor que 0") @Digits(integer = 12, fraction = 2) BigDecimal amount,
            @NotNull LocalDate dueDate) {}

    public record GenerateFeesResult(int created, int skipped, BigDecimal totalBilled, List<Long> skippedUnitIds) {}

    /** [debtReason]: motivo vigente de la deuda de la unidad (opcional, solo en GET /payments/fees). */
    public record FeeView(Long id, Long buildingId, Long unitId, String period, String type, String description,
                          BigDecimal amount, BigDecimal paidAmount, BigDecimal balance, LocalDate dueDate,
                          String status, boolean overdue, DebtReasonSummary debtReason) {
        public FeeView withDebtReason(DebtReasonSummary r) {
            return new FeeView(id, buildingId, unitId, period, type, description, amount, paidAmount, balance, dueDate, status, overdue, r);
        }
    }

    // ---- Motivo de deuda ----
    public record DebtReasonRequest(
            @NotBlank(message = "elige una categoria") String category,
            @Size(max = 500, message = "maximo 500 caracteres") String comment) {}

    public record DebtReasonView(Long id, Long buildingId, Long unitId, String category, String comment, String source,
                                 boolean current, Long createdBy, java.time.LocalDateTime createdAt, java.time.LocalDateTime updatedAt) {}

    public record DebtReasonSummary(String category, String comment, String source, java.time.LocalDateTime updatedAt) {}

    // ---- Avisos de pago del residente ----
    public record NoticeRequest(
            @NotNull Long feeId,
            @NotNull @DecimalMin(value = "0.01", message = "debe ser mayor que 0") BigDecimal amount,
            @NotNull @Pattern(regexp = "TRANSFER|DEPOSIT|YAPE_PLIN", message = "metodo invalido") String method,
            @NotBlank @Size(max = 80) String operationNumber,
            @NotNull LocalDate paidDate,
            @Size(max = 300) String note) {}
    public record NoticeDecision(@Size(max = 300) String note, Long movementId) {}

    // ---- Pagos ----
    public record PaymentRequest(
            @NotNull Long feeId,
            @NotNull @DecimalMin(value = "0.01", message = "debe ser mayor que 0") BigDecimal amount,
            @NotNull @Pattern(regexp = "CASH|TRANSFER|DEPOSIT|CARD|YAPE_PLIN", message = "metodo invalido") String method,
            @Size(max = 80) String reference,
            LocalDate paymentDate,
            @Size(max = 300) String notes) {}

    public record VoidRequest(@NotBlank @Size(max = 300) String reason) {}

    public record PaymentView(Long id, Long feeId, Long buildingId, Long unitId, Long registeredBy, BigDecimal amount,
                              String method, String reference, LocalDate paymentDate, String status, Long receiptId,
                              String receiptNumber, boolean reconciled, String notes, String voidReason, LocalDateTime createdAt,
                              // nuevos (null en pagos manuales y anteriores)
                              String cardLastFour, String cardBrand, String depositBankName, String depositAccountHolder,
                              String depositAccountMasked, Long settlementId) {}

    public record ReceiptView(Long id, String number, Long paymentId, Long feeId, Long buildingId, Long unitId,
                              String period, String concept, BigDecimal amount, BigDecimal balanceAfter, String method,
                              String status, LocalDateTime issuedAt,
                              // nuevos (null salvo en pagos en linea)
                              String depositBankName, String depositAccountHolder, String depositAccountMasked) {}

    // ---- Cuenta de deposito referencial del edificio ----
    public record DepositAccountRequest(
            @NotBlank @Size(max = 80) String bankName,
            @NotBlank @Size(max = 150) String accountHolder,
            @NotBlank @Size(max = 30) @Pattern(regexp = "^[0-9-]{6,30}$", message = "solo digitos y guiones") String accountNumber,
            @Size(max = 30) @Pattern(regexp = "^$|^[0-9-]{20,30}$", message = "CCI de 20 digitos") String cci,
            @Pattern(regexp = "^$|PEN|USD", message = "PEN o USD") String currency) {}

    /** accountNumber y cci llegan completos solo al ADMIN; al residente, enmascarados. */
    public record DepositAccountView(Long buildingId, String bankName, String accountHolder, String accountNumber,
                                     String accountNumberMasked, String cci, String currency, boolean masked,
                                     LocalDateTime updatedAt, boolean referential) {}

    // ---- Gastos ----
    public record ExpenseRequest(
            @NotNull Long buildingId,
            @NotNull @Pattern(regexp = "SALARIES|MAINTENANCE|UTILITIES|CLEANING|SECURITY|INSURANCE|REPAIRS|ADMINISTRATIVE|OTHER",
                    message = "categoria invalida") String category,
            @NotBlank @Size(max = 250) String description,
            @Size(max = 120) String supplier,
            @NotNull @DecimalMin(value = "0.01", message = "debe ser mayor que 0") BigDecimal amount,
            @NotNull LocalDate expenseDate,
            Long documentId) {}

    // ---- Agua ----
    public record TariffRequest(
            @NotNull Long buildingId,
            @NotNull @DecimalMin(value = "0.0001", message = "debe ser mayor que 0") BigDecimal pricePerM3,
            @NotNull @DecimalMin("0.00") BigDecimal fixedCharge) {}

    public record ReadingRequest(
            @NotNull Long unitId,
            @NotNull @Pattern(regexp = PERIOD_RE, message = "formato YYYY-MM") String period,
            @DecimalMin("0.0") BigDecimal previousReading,
            @NotNull @DecimalMin("0.0") BigDecimal currentReading,
            LocalDate readingDate,
            LocalDate dueDate) {}

    // ---- Banco ----
    public record MovementRequest(
            @NotNull Long buildingId,
            @NotNull LocalDate movementDate,
            @NotBlank @Size(max = 250) String description,
            @Size(max = 80) String reference,
            @NotNull @DecimalMin(value = "0.01", message = "debe ser mayor que 0") BigDecimal amount) {}

    public record ImportMovementsRequest(@NotNull Long buildingId, @NotEmpty List<@Valid MovementLine> lines) {}
    public record MovementLine(
            @NotNull LocalDate movementDate,
            @NotBlank @Size(max = 250) String description,
            @Size(max = 80) String reference,
            @NotNull @DecimalMin(value = "0.01", message = "debe ser mayor que 0") BigDecimal amount) {}

    public record ReconcileResult(int matched, int pendingMovements, int pendingPayments) {}

    public record MatchRequest(@NotNull Long paymentId) {}

    // ---- Liquidaciones de Culqi (simuladas) ----
    public record SettlementRequest(
            @NotNull Long buildingId,
            @NotNull LocalDate settlementDate,
            @Size(max = 80) String culqiReference,
            @NotEmpty List<@NotNull Long> paymentIds,
            @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal grossAmount,
            @NotNull @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal commissionAmount,
            @NotNull @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal igvAmount,
            @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal netAmount) {}

    public record SettlementMatchRequest(@NotNull Long movementId) {}

    public record SettlementView(Long id, Long buildingId, LocalDate settlementDate, String culqiReference,
                                 BigDecimal grossAmount, BigDecimal commissionAmount, BigDecimal igvAmount, BigDecimal netAmount,
                                 String status, Long bankMovementId, Long expenseId, List<Long> paymentIds,
                                 LocalDateTime createdAt, LocalDateTime matchedAt) {}

    /** Registra un pago a partir de un abono bancario sin emparejar (monto, fecha y referencia salen del abono). */
    public record RegisterFromMovementRequest(
            @NotNull Long feeId,
            @Pattern(regexp = "TRANSFER|DEPOSIT|YAPE_PLIN|CARD", message = "metodo invalido") String method) {}
}
