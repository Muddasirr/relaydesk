package io.github.muddasirr.relaydesk.messaging;

import java.time.Clock;
import java.time.Duration;

import io.github.muddasirr.relaydesk.ticket.TicketRepository;
import io.github.muddasirr.relaydesk.ticket.TicketService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Safety net for messages lost between commit and publish (broker down, pod killed): breaches
 * SLAs whose timers never fired and re-requests triage for tickets stuck in PENDING. Both
 * handlers are idempotent, so running alongside the normal path is harmless.
 */
@Component
public class Sweeper {

    private static final Logger log = LoggerFactory.getLogger(Sweeper.class);
    private static final Duration GRACE = Duration.ofMinutes(2);

    private final TicketRepository repository;
    private final TicketService tickets;
    private final DeskPublisher publisher;
    private final Clock clock;

    public Sweeper(TicketRepository repository, TicketService tickets, DeskPublisher publisher, Clock clock) {
        this.repository = repository;
        this.tickets = tickets;
        this.publisher = publisher;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${relaydesk.sweeper.interval:60s}", initialDelayString = "${relaydesk.sweeper.interval:60s}")
    public void sweep() {
        var now = clock.instant();
        for (var id : repository.overdue(now.minus(GRACE))) {
            tickets.load(id).ifPresent(t -> {
                if (tickets.checkSla(id, t.getSlaDueAt())) {
                    log.warn("SLA breach for ticket {} caught by sweeper (timer was lost)", id);
                }
            });
        }
        for (var id : repository.untriagedSince(now.minus(GRACE))) {
            publisher.requestTriage(id);
        }
    }
}
