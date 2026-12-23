package com.vidacruz.assistant;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Flux;

@Configuration
class ProtocolModelFallbackConfiguration {
    @Bean
    @ConditionalOnMissingBean(ProtocolModel.class)
    ProtocolModel unavailableProtocolModel() {
        return (instruction, context) -> Flux.error(new IllegalStateException("LLM model is not configured"));
    }
}
