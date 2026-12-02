package io.github.muddasirr.relaydesk.ticket;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketMessageRepository extends JpaRepository<TicketMessage, UUID> {

    List<TicketMessage> findByTicketIdOrderByCreatedAt(UUID ticketId);

    List<TicketMessage> findByTicketIdAndInternalFalseOrderByCreatedAt(UUID ticketId);
}
