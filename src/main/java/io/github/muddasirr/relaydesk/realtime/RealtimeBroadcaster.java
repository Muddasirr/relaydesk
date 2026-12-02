package io.github.muddasirr.relaydesk.realtime;

import java.util.Map;

import io.github.muddasirr.relaydesk.ticket.TicketEvents;

import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Pushes committed changes to STOMP topics:
 * <ul>
 *   <li>{@code /topic/queue}: agents' live queue (new tickets, triage, assignments, SLA breaches)</li>
 *   <li>{@code /topic/tickets.{id}}: the customer's conversation (public messages and status only)</li>
 *   <li>{@code /topic/tickets.{id}.internal}: agents only (internal notes)</li>
 * </ul>
 * Who may subscribe to what is enforced in {@link StompAuthInterceptor}.
 */
@Component
public class RealtimeBroadcaster {

    private final SimpMessagingTemplate ws;

    public RealtimeBroadcaster(SimpMessagingTemplate ws) {
        this.ws = ws;
    }

    @TransactionalEventListener
    void opened(TicketEvents.Opened e) {
        ws.convertAndSend("/topic/queue", new DeskEvent("ticket.opened", e.ticket().id(), e.ticket()));
    }

    @TransactionalEventListener
    void changed(TicketEvents.Changed e) {
        ws.convertAndSend("/topic/queue", new DeskEvent("ticket." + e.change(), e.ticket().id(), e.ticket()));
        ws.convertAndSend("/topic/tickets." + e.ticket().id(),
                new DeskEvent("status", e.ticket().id(), Map.of("status", e.ticket().status())));
    }

    @TransactionalEventListener
    void message(TicketEvents.MessagePosted e) {
        String topic = "/topic/tickets." + e.ticketId() + (e.message().internal() ? ".internal" : "");
        ws.convertAndSend(topic, new DeskEvent("message", e.ticketId(), e.message()));
    }
}
