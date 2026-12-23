package com.vidacruz.assistant;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.regex.Pattern;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
final class CorrelationIdFilter implements WebFilter {
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String supplied = exchange.getRequest().getHeaders().getFirst("X-Correlation-ID");
        String correlationId = supplied != null && SAFE_ID.matcher(supplied).matches()
                ? supplied : UUID.randomUUID().toString();
        exchange.getResponse().getHeaders().set("X-Correlation-ID", correlationId);
        ServerWebExchange correlated = exchange.mutate()
                .request(exchange.getRequest().mutate().headers(headers -> headers.set("X-Correlation-ID", correlationId)).build())
                .build();
        return chain.filter(correlated);
    }
}
