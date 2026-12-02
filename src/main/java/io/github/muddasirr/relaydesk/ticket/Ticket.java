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
import jakarta.persistence.Version;

@Entity
@Table(name = "tickets")
public class Ticket {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(name = "customer_id")
    private String customerId;
    private String subject;
    private String body;
    @Enumerated(EnumType.STRING)
    private Status status;
    @Enumerated(EnumType.STRING)
    private Priority priority;
    @Enumerated(EnumType.STRING)
    private Category category;
    @Column(name = "assignee_id")
    private String assigneeId;
    @Column(name = "sla_due_at")
    private Instant slaDueAt;
    @Column(name = "first_response_at")
    private Instant firstResponseAt;
    @Column(name = "sla_breached")
    private boolean slaBreached;
    @Enumerated(EnumType.STRING)
    @Column(name = "triage_status")
    private TriageStatus triageStatus;
    @Column(name = "triaged_by")
    private String triagedBy;
    @Column(name = "ai_summary")
    private String aiSummary;
    @Column(name = "ai_suggested_reply")
    private String aiSuggestedReply;
    /** Optimistic locking: concurrent agent edits based on a stale version fail with 409 instead of overwriting. */
    @Version
    private Long version;
    @Column(name = "created_at")
    private Instant createdAt;
    @Column(name = "updated_at")
    private Instant updatedAt;

    protected Ticket() {}

    Ticket(String customerId, String subject, String body, Instant now, Instant slaDueAt) {
        this.customerId = customerId;
        this.subject = subject;
        this.body = body;
        this.status = Status.OPEN;
        this.priority = Priority.NORMAL;
        this.triageStatus = TriageStatus.PENDING;
        this.slaDueAt = slaDueAt;
        this.createdAt = now;
        this.updatedAt = now;
    }

    void touch(Instant now) { this.updatedAt = now; }
    void setStatus(Status status) { this.status = status; }
    void setPriority(Priority priority) { this.priority = priority; }
    void setAssigneeId(String assigneeId) { this.assigneeId = assigneeId; }
    void setSlaDueAt(Instant slaDueAt) { this.slaDueAt = slaDueAt; }
    void markBreached() { this.slaBreached = true; }

    void recordFirstResponse(Instant at) {
        if (firstResponseAt == null) {
            firstResponseAt = at;
        }
    }

    void applyTriage(Category category, String summary, String suggestedReply, TriageStatus status, String by) {
        this.category = category;
        this.aiSummary = summary;
        this.aiSuggestedReply = suggestedReply;
        this.triageStatus = status;
        this.triagedBy = by;
    }

    public UUID getId() { return id; }
    public String getCustomerId() { return customerId; }
    public String getSubject() { return subject; }
    public String getBody() { return body; }
    public Status getStatus() { return status; }
    public Priority getPriority() { return priority; }
    public Category getCategory() { return category; }
    public String getAssigneeId() { return assigneeId; }
    public Instant getSlaDueAt() { return slaDueAt; }
    public Instant getFirstResponseAt() { return firstResponseAt; }
    public boolean isSlaBreached() { return slaBreached; }
    public TriageStatus getTriageStatus() { return triageStatus; }
    public String getTriagedBy() { return triagedBy; }
    public String getAiSummary() { return aiSummary; }
    public String getAiSuggestedReply() { return aiSuggestedReply; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
