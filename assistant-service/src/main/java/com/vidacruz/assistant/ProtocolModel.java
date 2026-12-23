package com.vidacruz.assistant;

import reactor.core.publisher.Flux;

interface ProtocolModel {
    Flux<String> select(String instruction, String contextAndQuestion);
}
