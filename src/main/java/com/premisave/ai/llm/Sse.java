package com.premisave.ai.llm;

import java.util.function.Consumer;

/**
 * Reads a server sent event stream one line at a time. The data lines are handed on. Anything that is not part of the event
 * format is kept, so an answer that came whole (a server or proxy that did not stream) can still be read at the end.
 */
final class Sse {

    private final Consumer<String> onData;
    private final StringBuilder other = new StringBuilder();
    private boolean sawData;

    Sse(Consumer<String> onData) {
        this.onData = onData;
    }

    void line(String line) {
        if (line == null || line.isEmpty() || line.startsWith(":") || line.startsWith("event:") || line.startsWith("id:") || line.startsWith("retry:")) {
            return;
        }
        if (line.startsWith("data:")) {
            sawData = true;
            String data = line.substring(5).strip();
            if (!data.isEmpty()) {
                onData.accept(data);
            }
            return;
        }
        other.append(line).append('\n');
    }

    boolean sawData() {
        return sawData;
    }

    /** What arrived outside the event format, joined. Empty for a proper stream. */
    String other() {
        return other.toString().strip();
    }
}
