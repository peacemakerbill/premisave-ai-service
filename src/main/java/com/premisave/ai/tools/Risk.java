package com.premisave.ai.tools;

/** What a tool call could do. It decides whether the person is asked first. */
public enum Risk {
    /** Only reads. */
    READ,
    /** Changes only what the agent itself owns, such as a report it writes. */
    SAFE,
    /** Changes data in a service. */
    WRITE,
    /** Moves money or approves a payment. */
    MONEY,
    /** Deletes something. */
    DELETE,
    /** Sends an email. */
    EMAIL
}
