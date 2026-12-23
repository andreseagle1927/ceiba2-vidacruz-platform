package com.vidacruz.assistant;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

@Component
@ConditionalOnExpression("T(org.springframework.util.StringUtils).hasText('${LLM_API_KEY:}')")
final class SpringAiProtocolModel implements ProtocolModel {
    private final ChatClient chatClient;

    SpringAiProtocolModel(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    @Override
    public Flux<String> select(String instruction, String contextAndQuestion) {
        return chatClient.prompt()
                .system(instruction)
                .user(contextAndQuestion)
                .stream()
                .content();
    }
}
