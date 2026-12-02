CREATE TABLE tickets (
    id                  uuid PRIMARY KEY,
    customer_id         text        NOT NULL,
    subject             text        NOT NULL,
    body                text        NOT NULL,
    status              text        NOT NULL CHECK (status IN ('OPEN', 'PENDING', 'RESOLVED')),
    priority            text        NOT NULL CHECK (priority IN ('LOW', 'NORMAL', 'HIGH', 'URGENT')),
    -- sortable form of priority, so the queue index can serve ORDER BY priority, due date
    priority_rank       smallint    GENERATED ALWAYS AS (
                            CASE priority WHEN 'URGENT' THEN 0 WHEN 'HIGH' THEN 1 WHEN 'NORMAL' THEN 2 ELSE 3 END) STORED,
    category            text,
    assignee_id         text,
    sla_due_at          timestamptz NOT NULL,
    first_response_at   timestamptz,
    sla_breached        boolean     NOT NULL DEFAULT false,
    triage_status       text        NOT NULL DEFAULT 'PENDING',
    triaged_by          text,
    ai_summary          text,
    ai_suggested_reply  text,
    version             bigint      NOT NULL DEFAULT 0,
    created_at          timestamptz NOT NULL,
    updated_at          timestamptz NOT NULL,
    search              tsvector    GENERATED ALWAYS AS (
                            setweight(to_tsvector('english', subject), 'A') ||
                            setweight(to_tsvector('english', body), 'B')) STORED
);
CREATE INDEX tickets_customer_idx ON tickets (customer_id, created_at DESC);
CREATE INDEX tickets_queue_idx ON tickets (priority_rank, sla_due_at) WHERE status = 'OPEN' AND assignee_id IS NULL;
CREATE INDEX tickets_sla_sweep_idx ON tickets (sla_due_at) WHERE first_response_at IS NULL AND NOT sla_breached;
CREATE INDEX tickets_search_idx ON tickets USING gin (search);

CREATE TABLE ticket_messages (
    id           uuid PRIMARY KEY,
    ticket_id    uuid        NOT NULL REFERENCES tickets (id) ON DELETE CASCADE,
    author_id    text        NOT NULL,
    author_role  text        NOT NULL CHECK (author_role IN ('CUSTOMER', 'AGENT')),
    body         text        NOT NULL,
    internal     boolean     NOT NULL DEFAULT false,
    created_at   timestamptz NOT NULL
);
CREATE INDEX ticket_messages_ticket_idx ON ticket_messages (ticket_id, created_at);
