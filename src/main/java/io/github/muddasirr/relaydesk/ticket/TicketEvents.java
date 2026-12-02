package io.github.muddasirr.relaydesk.ticket;

import java.time.Instant;
import java.util.UUID;

/**
 * Published inside the domain transaction and handled AFTER_COMMIT, so nothing is pushed to
 * WebSocket clients or RabbitMQ for a change that ends up rolled back.
 */
public final class TicketEvents {

    private TicketEvents() {}

    public record Opened(TicketViews.AgentTicket ticket) {}

    public record Changed(TicketViews.AgentTicket ticket, String change) {}

    public record MessagePosted(UUID ticketId, TicketViews.MessageView message) {}

    public record SlaScheduled(UUID ticketId, Priority priority, Instant dueAt) {}
}
