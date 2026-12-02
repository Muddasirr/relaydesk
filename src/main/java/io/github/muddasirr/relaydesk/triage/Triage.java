package io.github.muddasirr.relaydesk.triage;

import io.github.muddasirr.relaydesk.ticket.Category;
import io.github.muddasirr.relaydesk.ticket.Priority;

/** A triage decision: where the ticket goes, how urgent it is, and a draft reply for the agent to edit. */
public record Triage(Category category, Priority priority, String summary, String suggestedReply) {}
