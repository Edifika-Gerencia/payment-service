package com.edifika.payment.online.infrastructure.external.culqi;

import com.edifika.payment.online.domain.services.PaymentGateway.ChargeRequest;
import com.edifika.payment.shared.domain.model.valueobjects.Money;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Prueba manual contra el SANDBOX de Culqi (no corre en el build normal).
 * Activar con CULQI_SANDBOX_IT=true y las llaves de TEST en CULQI_SECRET_KEY / CULQI_PUBLIC_KEY.
 * Se niega a correr con llaves que no sean de test (sk_test_ / pk_test_). Nunca imprime las llaves.
 */
@EnabledIfEnvironmentVariable(named = "CULQI_SANDBOX_IT", matches = "true")
class CulqiSandboxTest {

    @Test
    void tokenizesTestVisaAndChargeIsApproved() throws Exception {
        String sk = System.getenv("CULQI_SECRET_KEY");
        String pk = System.getenv("CULQI_PUBLIC_KEY");
        assumeTrue(sk != null && sk.startsWith("sk_test_"), "Solo con llave secreta de TEST");
        assumeTrue(pk != null && pk.startsWith("pk_test_"), "Solo con llave publica de TEST");

        // 1) Tokenizar la tarjeta de prueba con la llave publica (lo que hara Culqi.js en el frontend)
        var body = JsonMapper.builder().build().writeValueAsString(Map.of(
                "card_number", "4111111111111111", "cvv", "123", "expiration_month", "09", "expiration_year", "2030",
                "email", "pruebas.sandbox@edifika.test"));
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        var tokenRes = http.send(HttpRequest.newBuilder(URI.create("https://secure.culqi.com/v2/tokens"))
                .header("Authorization", "Bearer " + pk).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(tokenRes.statusCode()).as("tokenizacion: " + tokenRes.body()).isBetween(200, 299);
        String token = JsonMapper.builder().build().readTree(tokenRes.body()).get("id").asString();
        assertThat(token).startsWith("tkn_test_");

        // 2) Cobrar con el adaptador real
        var gateway = new CulqiPaymentGateway(new CulqiProperties("https://api.culqi.com/v2", sk, Duration.ofSeconds(10), Duration.ofSeconds(30)));
        var result = gateway.charge(new ChargeRequest(token, Money.pen(new BigDecimal("10.00")), "pruebas.sandbox@edifika.test",
                "Edifika - Prueba sandbox", 1L, 1L, 1L));

        System.out.println("Sandbox Culqi -> approved=" + result.approved() + ", chargeId=" + result.providerTransactionId()
                + ", last4=" + result.cardLastFour() + ", brand=" + result.cardBrand() + ", reason=" + result.declineReason());
        assertThat(result.approved()).isTrue();
        assertThat(result.providerTransactionId()).startsWith("chr_test_");
        assertThat(result.cardLastFour()).isEqualTo("1111");
    }
}
