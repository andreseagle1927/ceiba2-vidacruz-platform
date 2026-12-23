package com.vidacruz.assistant;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
public final class ApiKeyFilter implements WebFilter {
    private final byte[] expected;

    public ApiKeyFilter(@Value("${APP_API_KEY}") String expected) {
        if (expected.isBlank()) {
            throw new IllegalStateException("APP_API_KEY must be configured");
        }
        this.expected = expected.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String path = exchange.getRequest().getPath().value();
        if (path.equals("/actuator/health") || path.startsWith("/actuator/health/")
                || path.equals("/docs/assistant/swagger-ui.html") || path.startsWith("/docs/assistant/swagger-ui/")
                || path.startsWith("/docs/assistant/v3/api-docs")
                || path.startsWith("/swagger-ui/")
                || path.startsWith("/webjars/")) {
            return chain.filter(exchange);
        }
        String supplied = exchange.getRequest().getHeaders().getFirst("X-API-Key");
        byte[] candidate = supplied == null ? new byte[0] : supplied.getBytes(StandardCharsets.UTF_8);
        if (MessageDigest.isEqual(expected, candidate)) {
            return chain.filter(exchange);
        }
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        return exchange.getResponse().setComplete();
    }
}
