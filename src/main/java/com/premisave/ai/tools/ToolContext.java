package com.premisave.ai.tools;

import com.premisave.ai.security.Principal;

/** Who a tool runs for, and where. [approvedBy] is set when the person approved this very call. */
public record ToolContext(Principal principal, String conversationId, String timezone, String approvedBy) {
}
