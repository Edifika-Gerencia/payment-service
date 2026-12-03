package com.edifika.payment.online.application.internal.sagas;

import com.edifika.payment.application.PaymentService;
import com.edifika.payment.application.PaymentService.PaymentData;
import com.edifika.payment.domain.BuildingDepositAccount;
import com.edifika.payment.domain.Fee;
import com.edifika.payment.infrastructure.BuildingDepositAccountRepository;
import com.edifika.payment.infrastructure.FeeRepository;
import com.edifika.payment.online.domain.exceptions.*;
import com.edifika.payment.online.domain.model.aggregates.OnlinePaymentAttempt;
import com.edifika.payment.online.domain.model.commands.ConfirmOnlinePaymentCommand;
import com.edifika.payment.online.domain.model.commands.RegisterOnlinePaymentCommand;
import com.edifika.payment.online.domain.model.entities.PaymentTransaction;
import com.edifika.payment.online.domain.model.valueobjects.DepositAccountSnapshot;
import com.edifika.payment.online.domain.model.valueobjects.OnlinePaymentStatus;
import com.edifika.payment.online.domain.model.valueobjects.PaymentDeclineReason;
import com.edifika.payment.online.domain.services.PaymentGateway;
import com.edifika.payment.online.domain.services.PaymentGateway.ChargeRequest;
import com.edifika.payment.online.domain.services.PaymentGateway.PaymentGatewayResult;
import com.edifika.payment.online.infrastructure.persistence.jpa.repositories.OnlinePaymentAttemptRepository;
import com.edifika.payment.shared.domain.model.valueobjects.Money;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Pago en linea de una cuota en tres pasos, sin mantener conexion de BD abierta durante la llamada HTTP:
 * <ol>
 *   <li>Registro (TX 1): lock de la cuota, idempotencia, validaciones, intento PROCESSING con el saldo de la cuota.</li>
 *   <li>Cobro (sin TX): pasarela.</li>
 *   <li>Cierre (TX 2): aprobado -> Payment REGISTERED + cuota + recibo; rechazado -> intento REJECTED.</li>
 * </ol>
 * Solo depende del puerto {@link PaymentGateway}; no conoce Culqi.
 */
@Service
public class PaymentSaga {
    private static final Logger LOG = LoggerFactory.getLogger(PaymentSaga.class);
    static final String VERIFICATION_MESSAGE = "El pago quedó en verificación; no lo intente de nuevo. Le avisaremos cuando se confirme.";
    static final String NO_DEPOSIT_ACCOUNT = "El edificio no tiene cuenta de depósito configurada";
    /** Un intento PROCESSING mas antiguo que esto se considera atascado (caida del servidor) y el ADMIN puede resolverlo. */
    static final Duration STUCK_AFTER = Duration.ofMinutes(10);

    private final FeeRepository fees;
    private final OnlinePaymentAttemptRepository attempts;
    private final BuildingDepositAccountRepository depositAccounts;
    private final PaymentService paymentService;
    private final PaymentGateway gateway;
    private final Access access;
    private final TransactionTemplate tx;
    private final String projectName;

    public record Outcome(OnlinePaymentAttempt attempt, boolean replayed) {}

    public PaymentSaga(FeeRepository fees, OnlinePaymentAttemptRepository attempts, BuildingDepositAccountRepository depositAccounts,
                       PaymentService paymentService, PaymentGateway gateway, Access access,
                       PlatformTransactionManager transactionManager,
                       @Value("${payment.online.project-name:Edifika}") String projectName) {
        this.fees = fees;
        this.attempts = attempts;
        this.depositAccounts = depositAccounts;
        this.paymentService = paymentService;
        this.gateway = gateway;
        this.access = access;
        this.tx = new TransactionTemplate(transactionManager);
        this.projectName = projectName;
    }

    public Outcome register(RegisterOnlinePaymentCommand cmd) {
        // la cuota debe ser de un departamento del usuario (o de un edificio del ADMIN). Antes de bloquear y de cobrar.
        Fee preview = fees.findById(cmd.feeId()).orElseThrow(() -> new DebtNotFoundException(cmd.feeId()));
        access.assertUnit(preview.getUnitId());

        // ---- 1. Registro (TX 1) ----
        Outcome registered = tx.execute(status -> {
            Fee fee = fees.findForUpdate(cmd.feeId()).orElseThrow(() -> new DebtNotFoundException(cmd.feeId()));
            var previous = attempts.findByIdempotencyKey(cmd.idempotencyKey());
            if (previous.isPresent()) {
                if (previous.get().isSameRequest(cmd.feeId(), cmd.userId(), cmd.paymentMethod())) return new Outcome(previous.get(), true);
                throw new IllegalStateException("La Idempotency-Key ya se usó para otro pago");
            }
            ensureCanBePaid(fee);
            if (attempts.existsByFeeIdAndStatusIn(fee.getId(), OnlinePaymentStatus.activeStatuses()))
                throw new PaymentAlreadyInProgressException();
            BuildingDepositAccount account = depositAccounts.findByBuildingId(fee.getBuildingId())
                    .orElseThrow(() -> BusinessException.conflict(NO_DEPOSIT_ACCOUNT));
            var attempt = OnlinePaymentAttempt.start(cmd.idempotencyKey(), fee.getId(), cmd.userId(), fee.getUnitId(), fee.getBuildingId(),
                    Money.pen(fee.getBalance()), cmd.paymentMethod(),
                    new DepositAccountSnapshot(account.getBankName(), account.getAccountHolder(), account.getAccountNumberMasked()));
            return new Outcome(attempts.saveAndFlush(attempt), false);
        });
        if (registered.replayed() || !cmd.paymentMethod().requiresGateway()) return registered;
        OnlinePaymentAttempt attempt = registered.attempt();

        // ---- 2. Cobro (sin transaccion) ----
        PaymentGatewayResult result;
        try {
            result = gateway.charge(new ChargeRequest(cmd.gatewayToken(), attempt.money(), cmd.payerEmail(),
                    projectName + " - Pago de deuda #" + attempt.getFeeId(), attempt.getId(), attempt.getFeeId(), attempt.getUnitId()));
        } catch (PaymentGatewayException e) {
            if (e.isOutcomeUnknown()) throw toPendingVerification(attempt.getId(), null, e);
            LOG.warn("Pasarela no disponible para el pago en linea #{}: {}", attempt.getId(), e.getMessage());
            result = PaymentGatewayResult.declined(null, PaymentDeclineReason.GATEWAY_ERROR, e.getMessage());
        } catch (RuntimeException e) {
            throw toPendingVerification(attempt.getId(), null, e);
        }

        // ---- 3. Cierre (TX 2) ----
        final PaymentGatewayResult r = result;
        if (r.approved()) {
            try {
                return new Outcome(tx.execute(s -> approve(attempt.getId(), gateway.providerName(), r.providerTransactionId(),
                        r.responseMessage(), r.cardLastFour(), r.cardBrand())), false);
            } catch (RuntimeException e) {
                LOG.error("INCONSISTENCIA: el cargo {} del pago en linea #{} fue APROBADO por {} pero no se pudo registrar; requiere conciliación manual",
                        r.providerTransactionId(), attempt.getId(), gateway.providerName(), e);
                try {
                    markPendingVerification(attempt.getId(), r.providerTransactionId(), "Aprobado por la pasarela; fallo el registro local");
                } catch (RuntimeException inner) {
                    LOG.error("No se pudo marcar en verificacion el pago en linea #{}", attempt.getId(), inner);
                }
                throw e;
            }
        }
        return new Outcome(tx.execute(s -> {
            var a = attempts.findForUpdate(attempt.getId()).orElseThrow(() -> new PaymentNotFoundException(attempt.getId()));
            a.reject(r.declineReason(), PaymentTransaction.failed(gateway.providerName(), r.providerTransactionId(), r.declineReason(), r.responseMessage()));
            return attempts.save(a);
        }), false);
    }

    /** El ADMIN aprueba o rechaza un pago en verificacion (o atascado en PROCESSING). */
    public OnlinePaymentAttempt confirmManually(ConfirmOnlinePaymentCommand cmd) {
        var current = attempts.findById(cmd.attemptId()).orElseThrow(() -> new PaymentNotFoundException(cmd.attemptId()));
        access.assertBuilding(current.getBuildingId());
        return tx.execute(s -> {
            var a = attempts.findForUpdate(cmd.attemptId()).orElseThrow(() -> new PaymentNotFoundException(cmd.attemptId()));
            if (a.getStatus().isFinal()) throw new IllegalStateException("El pago en linea ya fue " + (a.getStatus() == OnlinePaymentStatus.APPROVED ? "aprobado" : "rechazado"));
            if (a.getStatus() == OnlinePaymentStatus.PROCESSING && a.getUpdatedAt().isAfter(LocalDateTime.now().minus(STUCK_AFTER)))
                throw new IllegalStateException("El pago se está procesando; espere a que termine");
            String provider = cmd.provider() == null || cmd.provider().isBlank() ? "MANUAL" : cmd.provider().trim();
            String providerTx = cmd.providerTransactionId() != null && !cmd.providerTransactionId().isBlank() ? cmd.providerTransactionId().trim()
                    : a.latestWithProviderId().map(PaymentTransaction::getProviderTransactionId).orElse(null);
            if (cmd.approve()) {
                var card = a.latestWithProviderId();
                return approve(a.getId(), provider, providerTx, cmd.responseMessage() == null ? "Confirmado por el administrador" : cmd.responseMessage(),
                        card.map(PaymentTransaction::getCardLastFour).orElse(null), card.map(PaymentTransaction::getCardBrand).orElse(null));
            }
            a.reject(PaymentDeclineReason.GENERIC_DECLINE, PaymentTransaction.failed(provider, providerTx, PaymentDeclineReason.GENERIC_DECLINE,
                    cmd.responseMessage() == null ? "Rechazado por el administrador" : cmd.responseMessage()));
            return attempts.save(a);
        });
    }

    /** Dentro de una TX: Payment REGISTERED + cuota + recibo, y el intento queda APPROVED con el payment_id. */
    private OnlinePaymentAttempt approve(Long attemptId, String provider, String providerTxId, String message, String last4, String brand) {
        var a = attempts.findForUpdate(attemptId).orElseThrow(() -> new PaymentNotFoundException(attemptId));
        Fee fee = fees.findForUpdate(a.getFeeId()).orElseThrow(() -> new DebtNotFoundException(a.getFeeId()));
        var transaction = PaymentTransaction.success(provider, providerTxId, message).recordCard(last4, brand);
        var payment = paymentService.applyPayment(fee, new PaymentData(a.getAmount(), PaymentService.CULQI,
                providerTxId == null ? "ONLINE-" + a.getId() : providerTxId, LocalDate.now(), "Pago en linea #" + a.getId(),
                a.getUserId(), transaction.getCardLastFour(), transaction.getCardBrand(), a.depositSnapshot()));
        a.approve(payment.getId(), payment.getReceiptId(), transaction);
        return attempts.save(a);
    }

    private PaymentGatewayException toPendingVerification(Long attemptId, String providerTxId, RuntimeException cause) {
        LOG.error("Resultado desconocido del cobro del pago en linea #{}; queda en verificacion", attemptId, cause);
        try {
            markPendingVerification(attemptId, providerTxId, cause.getMessage());
        } catch (RuntimeException e) {
            LOG.error("No se pudo marcar en verificacion el pago en linea #{}", attemptId, e);
        }
        return new PaymentGatewayException(VERIFICATION_MESSAGE, cause);
    }

    private void markPendingVerification(Long attemptId, String providerTxId, String message) {
        tx.executeWithoutResult(s -> {
            var a = attempts.findForUpdate(attemptId).orElseThrow(() -> new PaymentNotFoundException(attemptId));
            if (!a.isActive()) return;
            a.markPendingVerification(PaymentTransaction.pending(gateway.providerName(), providerTxId, message));
            attempts.save(a);
        });
    }

    static void ensureCanBePaid(Fee fee) {
        if ("CANCELLED".equals(fee.getStatus())) throw new DebtAlreadyPaidException("La cuota está anulada");
        if ("PAID".equals(fee.getStatus()) || fee.getBalance().signum() <= 0) throw new DebtAlreadyPaidException("La cuota ya está pagada");
    }
}
