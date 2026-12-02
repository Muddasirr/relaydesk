package io.github.muddasirr.relaydesk.messaging;

import io.github.muddasirr.relaydesk.ticket.TicketService;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/** Receives SLA timers once their wait-queue TTL expires. */
@Component
public class SlaWorker {

    private final TicketService tickets;

    public SlaWorker(TicketService tickets) {
        this.tickets = tickets;
    }

    @RabbitListener(queues = RabbitTopology.SLA_CHECK)
    public void handle(Messages.SlaTimer timer) {
        tickets.checkSla(timer.ticketId(), timer.dueAt());
    }
}
