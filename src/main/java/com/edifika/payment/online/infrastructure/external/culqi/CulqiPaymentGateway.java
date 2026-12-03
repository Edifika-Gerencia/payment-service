package com.edifika.payment.online.infrastructure.external.culqi;

import com.edifika.payment.online.domain.exceptions.PaymentGatewayException;
import com.edifika.payment.online.domain.model.valueobjects.PaymentDeclineReason;
import com.edifika.payment.online.domain.services.PaymentGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Adaptador de Culqi (API v2). Unica clase que conoce Culqi. */
@Component
@ConditionalOnProperty(name = "payment.gateway.provider", havingValue = "culqi", matchIfMissing = true)
public class CulqiPaymentGateway implements PaymentGateway {
    private static final Logger LOG = LoggerFactory.getLogger(CulqiPaymentGateway.class);
    static final String PROVIDER = "CULQI";

    private final RestClient restClient;

    public CulqiPaymentGateway(CulqiProperties props) {
        if (props.secretKey() == null || props.secretKey().isBlank())
            throw new IllegalStateException("Falta culqi.secret-key (variable CULQI_SECRET_KEY). Configurela en .env o use PAYMENT_GATEWAY_PROVIDER=simulated");
        // HTTP/1.1 explicito: evita la negociacion h2c y deja timeouts predecibles
        var http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(props.connectTimeout()).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(props.readTimeout());
        this.restClient = RestClient.builder()
                .baseUrl(props.apiUrl())
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + props.secretKey())
                .build();
    }

    @Override
    public String providerName() { return PROVIDER; }

    @Override
    public PaymentGatewayResult charge(ChargeRequest request) {
        Map<String, String> metadata = new LinkedHashMap<>();
        if (request.paymentId() != null) metadata.put("payment_id", String.valueOf(request.paymentId()));
        if (request.debtId() != null) metadata.put("debt_id", String.valueOf(request.debtId()));
        if (request.unitId() != null) metadata.put("unit_id", String.valueOf(request.unitId()));
        var body = new CulqiChargeRequest(request.amount().toMinorUnits(), request.amount().currency(), request.payerEmail(),
                request.sourceToken(), CulqiChargeRequest.truncateDescription(request.description()), metadata);
        try {
            return restClient.post().uri("/charges")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(body)
                    .exchange((req, res) -> {
                        int status = res.getStatusCode().value();
                        if (status >= 200 && status < 300) {
                            CulqiChargeResponse ok;
                            try {
                                ok = res.bodyTo(CulqiChargeResponse.class);
                            } catch (RuntimeException e) {
                                throw PaymentGatewayException.outcomeUnknown("Respuesta ilegible de Culqi", e);
                            }
                            if (ok == null) throw PaymentGatewayException.outcomeUnknown("Respuesta vacia de Culqi", null);
                            return mapSuccess(ok);
                        }
                        if (status >= 400 && status < 500) {
                            CulqiErrorResponse err = null;
                            try { err = res.bodyTo(CulqiErrorResponse.class); } catch (RuntimeException ignored) { /* cuerpo no JSON */ }
                            return mapClientError(status, err);
                        }
                        throw new PaymentGatewayException("Culqi respondio HTTP " + status);
                    });
        } catch (PaymentGatewayException e) {
            throw e;
        } catch (RuntimeException e) {
            if (isConnectionFailure(e)) throw new PaymentGatewayException("No se pudo conectar con Culqi", e);
            throw PaymentGatewayException.outcomeUnknown("Sin respuesta confiable de Culqi (timeout o error de lectura)", e);
        }
    }

    private PaymentGatewayResult mapSuccess(CulqiChargeResponse r) {
        String merchantMessage = r.outcome() == null ? null : r.outcome().merchantMessage();
        if (r.outcome() != null && "venta_exitosa".equalsIgnoreCase(r.outcome().type())) {
            String last4 = r.source() == null ? null : r.source().lastFour();
            String brand = r.source() == null || r.source().iin() == null ? null : r.source().iin().cardBrand();
            return PaymentGatewayResult.approved(r.id(), merchantMessage, last4, brand);
        }
        if ("REVIEW".equalsIgnoreCase(r.actionCode()))
            return PaymentGatewayResult.declined(r.id(), PaymentDeclineReason.GENERIC_DECLINE, "3D Secure requerido (no soportado)");
        return PaymentGatewayResult.declined(r.id(), PaymentDeclineReason.GENERIC_DECLINE, merchantMessage);
    }

    private PaymentGatewayResult mapClientError(int status, CulqiErrorResponse err) {
        if (err != null && err.isCardError())
            return PaymentGatewayResult.declined(err.chargeId(), mapDecline(err.declineCode(), err.code()), err.merchantMessage());
        // llave invalida, request mal formado, etc.: es un problema nuestro, no de la tarjeta
        LOG.error("Culqi rechazo la solicitud (HTTP {}, type={}, code={}). Revise configuracion/llaves.", status,
                err == null ? null : err.type(), err == null ? null : err.code());
        return PaymentGatewayResult.declined(err == null ? null : err.chargeId(), PaymentDeclineReason.GATEWAY_ERROR,
                err == null ? "HTTP " + status : err.merchantMessage());
    }

    static PaymentDeclineReason mapDecline(String declineCode, String code) {
        var byDecline = fromCode(declineCode);
        if (byDecline != null) return byDecline;
        var byCode = fromCode(code);
        return byCode != null ? byCode : PaymentDeclineReason.GENERIC_DECLINE;
    }

    private static PaymentDeclineReason fromCode(String c) {
        if (c == null) return null;
        return switch (c.trim().toLowerCase()) {
            case "insufficient_funds" -> PaymentDeclineReason.INSUFFICIENT_FUNDS;
            case "incorrect_cvv", "invalid_cvv" -> PaymentDeclineReason.INCORRECT_CVV;
            case "contact_issuer", "issuer_decline_operation", "issuer_not_available" -> PaymentDeclineReason.CONTACT_ISSUER;
            case "stolen_card", "lost_card", "fraudulent" -> PaymentDeclineReason.CARD_NOT_ALLOWED;
            default -> null;
        };
    }

    /** El cargo no se hizo: no hubo conexion. */
    static boolean isConnectionFailure(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause())
            if (t instanceof ConnectException || t instanceof HttpConnectTimeoutException || t instanceof UnknownHostException) return true;
        return false;
    }
}
