package com.premisave.ai.agent;

import com.premisave.ai.store.ChatStore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Runs once the service is up: a run that was in progress when the last copy stopped will never finish, so it is closed. */
@Component
public class StartupTasks {

    private static final Logger log = LoggerFactory.getLogger(StartupTasks.class);

    private final ChatStore chats;

    public StartupTasks(ChatStore chats) {
        this.chats = chats;
    }

    @EventListener(ApplicationReadyEvent.class)
    void onReady() {
        try {
            int n = chats.interruptRunning();
            if (n > 0) {
                log.info("{} conversation(s) were interrupted by the restart and were closed.", n);
            }
        } catch (RuntimeException e) {
            log.warn("Could not close interrupted runs: {}", e.getMessage());
        }
    }
}
