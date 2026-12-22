package io.nexuspay.fraud.ai;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class FraudAiConfig {

    @Bean
    @ConditionalOnMissingBean(ChatModel.class)
    public ChatModel heuristicFraudChatModel(JsonMapper jsonMapper) {
        return new HeuristicFraudChatModel(jsonMapper);
    }

    @Bean
    @ConditionalOnMissingBean(ChatClient.class)
    public ChatClient fraudChatClient(ChatModel chatModel) {
        return ChatClient.builder(chatModel).build();
    }
}
