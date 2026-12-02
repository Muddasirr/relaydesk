package io.github.muddasirr.relaydesk.messaging;

import io.github.muddasirr.relaydesk.ticket.Ticket;
import io.github.muddasirr.relaydesk.ticket.TicketService;
import io.github.muddasirr.relaydesk.ticket.TriageStatus;
import io.github.muddasirr.relaydesk.triage.Triager;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Consumes triage requests. The model call happens outside any database transaction, so a slow
 * LLM response never holds a pooled connection. Exceptions are retried with backoff by the
 * listener container (see application.yml), then the message is rejected into the DLQ.
 */
@Component
public class TriageWorker {

    private final TicketService tickets;
    private final Triager triager;
    private final MeterRegistry meters;

    public TriageWorker(TicketService tickets, Triager triager, MeterRegistry meters) {
        this.tickets = tickets;
        this.triager = triager;
        this.meters = meters;
    }

    @RabbitListener(queues = RabbitTopology.TRIAGE)
    public void handle(Messages.TriageRequest request) {
        Ticket ticket = tickets.load(request.ticketId()).orElse(null);
        if (ticket == null || ticket.getTriageStatus() != TriageStatus.PENDING) {
            return;
        }
        Timer.Sample sample = Timer.start(meters);
        String outcome = "error";
        try {
            Triager.Result result = triager.triage(ticket.getSubject(), ticket.getBody());
            tickets.applyTriage(ticket.getId(), result.triage(), result.by(), result.fallback());
            outcome = result.fallback() ? "fallback" : "ok";
        } finally {
            sample.stop(meters.timer("desk.triage", "outcome", outcome));
        }
    }
}
