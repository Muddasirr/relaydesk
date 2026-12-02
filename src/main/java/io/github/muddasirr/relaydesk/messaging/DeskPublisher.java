package io.github.muddasirr.relaydesk.messaging;

import io.github.muddasirr.relaydesk.ticket.TicketEvents;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends work to RabbitMQ only after the database commit, so a worker can never pick up a ticket
 * that doesn't exist yet. If the broker is unreachable at that moment, the sweeper re-drives
 * anything left behind (see {@link Sweeper}).
 */
@Component
public class DeskPublisher {

    private final RabbitTemplate rabbit;

    public DeskPublisher(RabbitTemplate rabbit) {
        this.rabbit = rabbit;
    }

    @TransactionalEventListener
    void onOpened(TicketEvents.Opened e) {
        requestTriage(e.ticket().id());
    }

    @TransactionalEventListener
    void onSlaScheduled(TicketEvents.SlaScheduled e) {
        rabbit.convertAndSend(RabbitTopology.EXCHANGE, RabbitTopology.slaWaitKey(e.priority()),
                new Messages.SlaTimer(e.ticketId(), e.dueAt()));
    }

    public void requestTriage(java.util.UUID ticketId) {
        rabbit.convertAndSend(RabbitTopology.EXCHANGE, "triage", new Messages.TriageRequest(ticketId));
    }
}
