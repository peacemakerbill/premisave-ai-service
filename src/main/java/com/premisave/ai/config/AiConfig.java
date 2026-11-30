package com.premisave.ai.config;

import com.premisave.ai.security.RateLimiter;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The clock, the per person rate limit and the threads the agent runs on. */
@Configuration
public class AiConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    RateLimiter rateLimiter(Clock clock) {
        return new RateLimiter(clock);
    }

    /** One cheap virtual thread per run, so many chats can wait on a model at once without a pool to size. */
    @Bean(destroyMethod = "shutdown")
    ExecutorService aiExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }
}
