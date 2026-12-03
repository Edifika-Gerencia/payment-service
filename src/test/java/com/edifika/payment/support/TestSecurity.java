package com.edifika.payment.support;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Arrays;

/** Simula el usuario autenticado tal como lo deja JwtAuthenticationFilter (id en details, roles con ROLE_). */
public final class TestSecurity {
    private TestSecurity() {}

    public static void as(Long userId, String email, String... roles) {
        var auth = new UsernamePasswordAuthenticationToken(email, null,
                Arrays.stream(roles).map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList());
        auth.setDetails(userId);
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    public static void clear() { SecurityContextHolder.clearContext(); }
}
