package io.github.muddasirr.relaydesk.ticket;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "ticket_messages")
public class TicketMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(name = "ticket_id")
    private UUID ticketId;
    @Column(name = "author_id")
    private String authorId;
    @Enumerated(EnumType.STRING)
    @Column(name = "author_role")
    private AuthorRole authorRole;
    private String body;
    /** Internal notes are visible to agents only, never sent to the customer's channel. */
    private boolean internal;
    @Column(name = "created_at")
    private Instant createdAt;

    protected TicketMessage() {}

    TicketMessage(UUID ticketId, String authorId, AuthorRole role, String body, boolean internal, Instant at) {
        this.ticketId = ticketId;
        this.authorId = authorId;
        this.authorRole = role;
        this.body = body;
        this.internal = internal;
        this.createdAt = at;
    }

    public UUID getId() { return id; }
    public UUID getTicketId() { return ticketId; }
    public String getAuthorId() { return authorId; }
    public AuthorRole getAuthorRole() { return authorRole; }
    public String getBody() { return body; }
    public boolean isInternal() { return internal; }
    public Instant getCreatedAt() { return createdAt; }
}
