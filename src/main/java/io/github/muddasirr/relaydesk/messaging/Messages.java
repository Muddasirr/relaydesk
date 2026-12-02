package io.github.muddasirr.relaydesk.messaging;

import java.time.Instant;
import java.util.UUID;

public final class Messages {

    private Messages() {}

    public record TriageRequest(UUID ticketId) {}

    public record SlaTimer(UUID ticketId, Instant dueAt) {}
}
