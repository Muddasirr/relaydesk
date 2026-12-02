package io.github.muddasirr.relaydesk.ticket;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface TicketRepository extends JpaRepository<Ticket, UUID> {

    /**
     * SELECT ... FOR UPDATE. Background workers (triage, SLA) and agents write the same row; taking
     * the row lock first makes them queue instead of failing each other's optimistic version check.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Ticket t where t.id = ?1")
    java.util.Optional<Ticket> lockById(UUID id);

    List<Ticket> findByCustomerIdOrderByCreatedAtDesc(String customerId);

    @Query("select t from Ticket t where t.status = io.github.muddasirr.relaydesk.ticket.Status.OPEN "
            + "order by t.slaDueAt")
    List<Ticket> openQueue();

    @Query("select t.id from Ticket t where t.firstResponseAt is null and t.slaBreached = false "
            + "and t.status <> io.github.muddasirr.relaydesk.ticket.Status.RESOLVED and t.slaDueAt < ?1")
    List<UUID> overdue(Instant now);

    @Query("select t.id from Ticket t where t.triageStatus = io.github.muddasirr.relaydesk.ticket.TriageStatus.PENDING "
            + "and t.createdAt < ?1")
    List<UUID> untriagedSince(Instant before);
}
