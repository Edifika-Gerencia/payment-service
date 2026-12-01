package com.edifika.payment.shared.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Map;

/** Envia notificaciones al microservicio Notification. Nunca rompe la operacion principal. */
@Component
public class NotificationClient {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationClient.class);
    private final RestClient client;

    public NotificationClient(@Value("${services.notification.url:http://localhost:8087}") String url) {
        this.client = RestClient.builder().baseUrl(url).build();
    }

    public void notifyUser(Long userId, String title, String content) {
        try {
            String auth = null;
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes s)
                auth = s.getRequest().getHeader(HttpHeaders.AUTHORIZATION);
            client.post().uri("/api/v1/notifications").header(HttpHeaders.AUTHORIZATION, auth)
                    .body(Map.of("userId", userId, "title", title, "content", content)).retrieve().toBodilessEntity();
        } catch (Exception e) {
            LOG.warn("No se pudo enviar la notificacion al usuario {}: {}", userId, e.getMessage());
        }
    }
}
