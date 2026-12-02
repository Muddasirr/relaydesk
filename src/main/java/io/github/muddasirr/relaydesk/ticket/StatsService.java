package io.github.muddasirr.relaydesk.ticket;

import java.time.Instant;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Dashboard numbers. Every agent's screen polls these, so they're cached in Redis for a few
 * seconds and shared by all replicas: N agents cost one query per TTL, not N.
 */
@Service
public class StatsService {

    public static final String CACHE = "desk-stats";

    private final JdbcClient jdbc;

    public StatsService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record DeskStats(long open, long pending, long resolved, long unassigned, long slaBreached,
                            Double avgFirstResponseMinutes, Instant computedAt) {}

    @Cacheable(CACHE)
    public DeskStats stats() {
        return jdbc.sql("""
                SELECT count(*) FILTER (WHERE status = 'OPEN')                            AS open,
                       count(*) FILTER (WHERE status = 'PENDING')                         AS pending,
                       count(*) FILTER (WHERE status = 'RESOLVED')                        AS resolved,
                       count(*) FILTER (WHERE status = 'OPEN' AND assignee_id IS NULL)    AS unassigned,
                       count(*) FILTER (WHERE sla_breached)                               AS sla_breached,
                       avg(extract(epoch FROM first_response_at - created_at) / 60)
                           FILTER (WHERE first_response_at IS NOT NULL)                   AS avg_first_response_minutes,
                       now()                                                              AS computed_at
                FROM tickets""").query(DeskStats.class).single();
    }
}
