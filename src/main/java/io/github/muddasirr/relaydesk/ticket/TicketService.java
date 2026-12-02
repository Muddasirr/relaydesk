package io.github.muddasirr.relaydesk.ticket;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.github.muddasirr.relaydesk.DeskProperties;
import io.github.muddasirr.relaydesk.ticket.TicketViews.AgentTicket;
import io.github.muddasirr.relaydesk.ticket.TicketViews.CustomerTicket;
import io.github.muddasirr.relaydesk.ticket.TicketViews.MessageView;
import io.github.muddasirr.relaydesk.ticket.TicketViews.SearchHit;
import io.github.muddasirr.relaydesk.triage.Triage;
import io.github.muddasirr.relaydesk.web.DeskException;
import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TicketService {

    private final TicketRepository tickets;
    private final TicketMessageRepository messages;
    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;
    private final DeskProperties.Sla sla;
    private final Clock clock;
    private final MeterRegistry meters;

    public TicketService(TicketRepository tickets, TicketMessageRepository messages, JdbcClient jdbc,
                         ApplicationEventPublisher events, DeskProperties props, Clock clock, MeterRegistry meters) {
        this.tickets = tickets;
        this.messages = messages;
        this.jdbc = jdbc;
        this.events = events;
        this.sla = props.sla();
        this.clock = clock;
        this.meters = meters;
    }

    // ---- customer side ---------------------------------------------------------------------

    @Transactional
    public CustomerTicket open(String customerId, String subject, String body) {
        Instant now = now();
        Ticket t = tickets.save(new Ticket(customerId, subject, body, now, now.plus(sla.of(Priority.NORMAL))));
        events.publishEvent(new TicketEvents.Opened(agentView(t)));
        events.publishEvent(new TicketEvents.SlaScheduled(t.getId(), t.getPriority(), t.getSlaDueAt()));
        return CustomerTicket.of(t, List.of());
    }

    @Transactional(readOnly = true)
    public List<CustomerTicket> mine(String customerId) {
        return tickets.findByCustomerIdOrderByCreatedAtDesc(customerId).stream()
                .map(t -> CustomerTicket.of(t, List.of())).toList();
    }

    @Transactional(readOnly = true)
    public CustomerTicket forCustomer(UUID id, String customerId) {
        Ticket t = tickets.findById(id).filter(x -> x.getCustomerId().equals(customerId))
                .orElseThrow(() -> DeskException.notFound("Ticket " + id));
        return CustomerTicket.of(t, messages.findByTicketIdAndInternalFalseOrderByCreatedAt(id));
    }

    @Transactional
    public MessageView customerReply(UUID id, String customerId, String body) {
        Ticket t = owned(id, customerId);
        if (t.getStatus() == Status.RESOLVED || t.getStatus() == Status.PENDING) {
            t.setStatus(Status.OPEN); // a customer reply re-opens the conversation
            events.publishEvent(new TicketEvents.Changed(agentView(t), "reopened"));
        }
        return post(t, customerId, AuthorRole.CUSTOMER, body, false);
    }

    public boolean isOwner(UUID ticketId, String customerId) {
        return tickets.findById(ticketId).map(t -> t.getCustomerId().equals(customerId)).orElse(false);
    }

    // ---- agent side ------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<AgentTicket> queue() {
        return tickets.openQueue().stream().map(t -> AgentTicket.of(t, List.of())).toList();
    }

    @Transactional(readOnly = true)
    public AgentTicket forAgent(UUID id) {
        return agentView(find(id));
    }

    /**
     * Hand the agent the most urgent unassigned ticket. One statement, with SKIP LOCKED, so
     * twenty agents pressing "next" at once get twenty different tickets and nobody waits.
     */
    @Transactional
    public Optional<AgentTicket> claimNext(String agentId) {
        Optional<UUID> claimed = jdbc.sql("""
                UPDATE tickets SET assignee_id = ?, version = version + 1, updated_at = now()
                WHERE id = (
                    SELECT id FROM tickets
                    WHERE status = 'OPEN' AND assignee_id IS NULL
                    ORDER BY priority_rank, sla_due_at
                    LIMIT 1
                    FOR UPDATE SKIP LOCKED)
                RETURNING id""").param(agentId).query(UUID.class).optional();
        return claimed.map(id -> {
            AgentTicket view = agentView(find(id));
            events.publishEvent(new TicketEvents.Changed(view, "assigned"));
            return view;
        });
    }

    @Transactional
    public MessageView agentReply(UUID id, String agentId, String body, boolean internal) {
        Ticket t = lock(id);
        if (!internal) {
            t.recordFirstResponse(now());
            if (t.getStatus() == Status.OPEN) {
                t.setStatus(Status.PENDING); // waiting on the customer
            }
            if (t.getAssigneeId() == null) {
                t.setAssigneeId(agentId);
            }
        }
        return post(t, agentId, AuthorRole.AGENT, body, internal);
    }

    /** Agent edits carry the version they were based on; a stale one gets 409 instead of a lost update. */
    @Transactional
    public AgentTicket update(UUID id, long expectedVersion, Status status, Priority priority, String assigneeId) {
        Ticket t = lock(id);
        if (t.getVersion() != expectedVersion) {
            throw DeskException.conflict("STALE_VERSION", "Ticket is at version " + t.getVersion());
        }
        if (status != null) {
            t.setStatus(status);
        }
        if (assigneeId != null) {
            t.setAssigneeId(assigneeId.isBlank() ? null : assigneeId);
        }
        if (priority != null && priority != t.getPriority()) {
            reprioritise(t, priority);
        }
        t.touch(now());
        tickets.flush(); // surface version conflicts here, as a 409, not at commit
        AgentTicket view = agentView(t);
        events.publishEvent(new TicketEvents.Changed(view, "updated"));
        return view;
    }

    @Transactional(readOnly = true)
    public List<SearchHit> search(String query) {
        return jdbc.sql("""
                SELECT id, subject, status, priority, ts_rank(search, q) AS rank,
                       ts_headline('english', body, q, 'MaxFragments=1,MaxWords=18,MinWords=6') AS snippet
                FROM tickets, websearch_to_tsquery('english', ?) AS q
                WHERE search @@ q
                ORDER BY rank DESC, created_at DESC
                LIMIT 20""").param(query).query(SearchHit.class).list();
    }

    // ---- workers ---------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Optional<Ticket> load(UUID id) {
        return tickets.findById(id);
    }

    /** Store the triage result. If it says the ticket is more urgent, the SLA clock moves up too. */
    @Transactional
    public void applyTriage(UUID id, Triage triage, String by, boolean fallback) {
        Ticket t = lock(id);
        if (t.getTriageStatus() != TriageStatus.PENDING) {
            return; // redelivered message: already applied
        }
        t.applyTriage(triage.category(), triage.summary(), triage.suggestedReply(),
                fallback ? TriageStatus.FALLBACK : TriageStatus.DONE, by);
        if (triage.priority().moreUrgentThan(t.getPriority()) && t.getFirstResponseAt() == null) {
            reprioritise(t, triage.priority());
        }
        t.touch(now());
        events.publishEvent(new TicketEvents.Changed(agentView(t), "triaged"));
    }

    /**
     * Called when an SLA timer fires. The timer carries the due date it was scheduled for; if the
     * ticket's due date has since moved (re-prioritised), this timer is stale and is ignored, so
     * timers never need to be cancelled.
     */
    @Transactional
    public boolean checkSla(UUID id, Instant scheduledDueAt) {
        Ticket t = tickets.lockById(id).orElse(null);
        if (t == null || !t.getSlaDueAt().equals(scheduledDueAt) || t.getFirstResponseAt() != null
                || t.isSlaBreached() || t.getStatus() == Status.RESOLVED) {
            return false;
        }
        t.markBreached();
        t.setPriority(t.getPriority().escalate());
        t.touch(now());
        meters.counter("desk.sla.breaches", "category", String.valueOf(t.getCategory())).increment();
        events.publishEvent(new TicketEvents.Changed(agentView(t), "sla_breached"));
        return true;
    }

    // ---- helpers ---------------------------------------------------------------------------

    private void reprioritise(Ticket t, Priority priority) {
        t.setPriority(priority);
        if (t.getFirstResponseAt() == null) {
            t.setSlaDueAt(now().plus(sla.of(priority)));
            events.publishEvent(new TicketEvents.SlaScheduled(t.getId(), priority, t.getSlaDueAt()));
        }
    }

    private MessageView post(Ticket t, String author, AuthorRole role, String body, boolean internal) {
        Instant now = now();
        t.touch(now);
        TicketMessage m = messages.save(new TicketMessage(t.getId(), author, role, body, internal, now));
        MessageView view = MessageView.of(m);
        events.publishEvent(new TicketEvents.MessagePosted(t.getId(), view));
        return view;
    }

    private AgentTicket agentView(Ticket t) {
        return AgentTicket.of(t, t.getId() == null ? List.of() : messages.findByTicketIdOrderByCreatedAt(t.getId()));
    }

    private Ticket find(UUID id) {
        return tickets.findById(id).orElseThrow(() -> DeskException.notFound("Ticket " + id));
    }

    private Ticket lock(UUID id) {
        return tickets.lockById(id).orElseThrow(() -> DeskException.notFound("Ticket " + id));
    }

    private Ticket owned(UUID id, String customerId) {
        // someone else's ticket is indistinguishable from a missing one
        return tickets.lockById(id).filter(t -> t.getCustomerId().equals(customerId))
                .orElseThrow(() -> new DeskException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Ticket " + id + " not found"));
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
