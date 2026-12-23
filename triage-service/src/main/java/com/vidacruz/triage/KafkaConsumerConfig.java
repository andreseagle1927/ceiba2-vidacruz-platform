package com.vidacruz.triage;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
class KafkaConsumerConfig {
    @Bean
    DefaultErrorHandler kafkaListenerErrorHandler(KafkaTemplate<String, String> kafka, MeterRegistry metrics) {
        DeadLetterPublishingRecoverer deadLetter = new DeadLetterPublishingRecoverer(kafka,
                (record, error) -> new org.apache.kafka.common.TopicPartition(record.topic() + ".DLT", record.partition()));
        DefaultErrorHandler handler = new DefaultErrorHandler((record, error) -> {
            metrics.counter("triage.alerts.dead_lettered").increment();
            deadLetter.accept(record, error);
        }, new FixedBackOff(1_000L, 3L));
        handler.setRetryListeners((record, error, deliveryAttempt) ->
                metrics.counter("triage.alerts.delivery_retries").increment());
        handler.addNotRetryableExceptions(IllegalArgumentException.class, NonRetryableAlertException.class);
        return handler;
    }
}

final class NonRetryableAlertException extends RuntimeException {
    NonRetryableAlertException(String message, Throwable cause) {
        super(message, cause);
    }
}
