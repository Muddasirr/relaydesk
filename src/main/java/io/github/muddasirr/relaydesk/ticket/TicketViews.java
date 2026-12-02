package io.github.muddasirr.relaydesk.ticket;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What each audience is allowed to see. Customers never see AI drafts, internal notes or assignees. */
public final class TicketViews {

    private TicketViews() {}

    public record MessageView(UUID id, String authorId, AuthorRole authorRole, String body, boolean internal,
                              Instant createdAt) {
        static MessageView of(TicketMessage m) {
            return new MessageView(m.getId(), m.getAuthorId(), m.getAuthorRole(), m.getBody(), m.isInternal(),
                    m.getCreatedAt());
        }
    }

    public record CustomerTicket(UUID id, String subject, String body, Status status, Instant createdAt,
                                 List<MessageView> messages) {
        static CustomerTicket of(Ticket t, List<TicketMessage> publicMessages) {
            return new CustomerTicket(t.getId(), t.getSubject(), t.getBody(), t.getStatus(), t.getCreatedAt(),
                    publicMessages.stream().map(MessageView::of).toList());
        }
    }

    public record AgentTicket(UUID id, String customerId, String subject, String body, Status status,
                              Priority priority, Category category, String assigneeId, Instant slaDueAt,
                              Instant firstResponseAt, boolean slaBreached, TriageStatus triageStatus,
                              String triagedBy, String aiSummary, String aiSuggestedReply, long version,
                              Instant createdAt, List<MessageView> messages) {
        static AgentTicket of(Ticket t, List<TicketMessage> messages) {
            return new AgentTicket(t.getId(), t.getCustomerId(), t.getSubject(), t.getBody(), t.getStatus(),
                    t.getPriority(), t.getCategory(), t.getAssigneeId(), t.getSlaDueAt(), t.getFirstResponseAt(),
                    t.isSlaBreached(), t.getTriageStatus(), t.getTriagedBy(), t.getAiSummary(),
                    t.getAiSuggestedReply(), t.getVersion() == null ? 0 : t.getVersion(), t.getCreatedAt(),
                    messages.stream().map(MessageView::of).toList());
        }
    }

    public record SearchHit(UUID id, String subject, String status, String priority, double rank, String snippet) {}
}
