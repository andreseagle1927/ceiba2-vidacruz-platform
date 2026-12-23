package com.vidacruz.triage;
import org.springframework.context.annotation.*;import org.springframework.web.reactive.function.client.WebClient;
@Configuration class HttpClientConfig {@Bean WebClient.Builder webClientBuilder(){return WebClient.builder();}}
