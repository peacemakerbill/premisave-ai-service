package com.premisave.ai.llm;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The HTTP sender and the two clients that share the Chat Completions format. */
@Configuration
public class LlmConfig {

    @Bean
    HttpTransport httpTransport() {
        return new JdkHttpTransport();
    }

    @Bean
    LlmClient openAiClient(HttpTransport transport) {
        return new OpenAiClient(ProviderId.OPENAI, transport, 700);
    }

    @Bean
    LlmClient deepSeekClient(HttpTransport transport) {
        return new OpenAiClient(ProviderId.DEEPSEEK, transport, 700);
    }
}
