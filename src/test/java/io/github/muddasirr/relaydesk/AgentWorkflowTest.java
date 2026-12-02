package io.github.muddasirr.relaydesk;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import io.github.muddasirr.relaydesk.ticket.StatsService;
import io.github.muddasirr.relaydesk.ticket.TicketService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AgentWorkflowTest extends IntegrationTest {

    @Autowired TicketService tickets;
    @Autowired StatsService stats;
    @Autowired StringRedisTemplate redis;
    @Autowired JdbcClient jdbc;

    @Test
    void agentsPressingNextAtTheSameTimeGetDifferentTickets() throws Exception {
        jdbc.sql("UPDATE tickets SET assignee_id = 'someone-else' WHERE assignee_id IS NULL").update();
        for (int i = 0; i < 12; i++) {
            openTicket(customer(), "Question " + i, "General question number " + i);
        }
        List<Future<UUID>> claims = new ArrayList<>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 12; i++) {
                String agent = "agent-" + i;
                claims.add(pool.submit(() -> tickets.claimNext(agent).map(t -> t.id()).orElseThrow()));
            }
        }
        Set<UUID> distinct = new HashSet<>();
        for (var c : claims) {
            distinct.add(c.get());
        }
        assertThat(distinct).hasSize(12);
        assertThat(tickets.claimNext("late-agent")).isEmpty();
    }

    @Test
    void nextTicketIsTheMostUrgent() throws Exception {
        jdbc.sql("UPDATE tickets SET assignee_id = 'someone-else' WHERE assignee_id IS NULL").update();
        openTicket(customer(), "Feature idea", "It would be nice to have dark mode.");
        UUID urgent = openTicket(customer(), "Security issue", "I think our account was hacked, data loss risk.");
        await().atMost(Duration.ofSeconds(20)).until(() -> "URGENT".equals(agentView(urgent).get("priority").asText()));

        mvc.perform(post("/agent/api/queue/next").header("Authorization", agent()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(urgent.toString()));
    }

    @Test
    void staleEditsAreRejected() throws Exception {
        UUID id = openTicket(customer(), "Login loop", "I keep getting sent back to the sign-in page.");
        await().atMost(Duration.ofSeconds(20)).until(() -> !"PENDING".equals(agentView(id).get("triageStatus").asText()));
        long version = agentView(id).get("version").asLong();
        String agent = agent();

        patchTicket(agent, id, "{\"version\":%d,\"status\":\"RESOLVED\"}".formatted(version)).andExpect(status().isOk());
        patchTicket(agent, id, "{\"version\":%d,\"priority\":\"LOW\"}".formatted(version))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));
    }

    @Test
    void fullTextSearchMatchesWordFormsAndHighlights() throws Exception {
        String marker = "zebracorn" + UUID.randomUUID().toString().substring(0, 6);
        UUID id = openTicket(customer(), "Refunds for " + marker, "We were refunded the wrong amount for " + marker);

        var hits = getJson(agent(), "/agent/api/search?q=" + marker + " refund");
        assertThat(hits).hasSize(1);
        assertThat(hits.get(0).get("id").asText()).isEqualTo(id.toString());
        assertThat(hits.get(0).get("snippet").asText()).contains("<b>");
    }

    @Test
    void statsAreCachedInRedis() throws Exception {
        redis.delete(StatsService.CACHE + "::SimpleKey []");
        long before = stats.stats().open();
        openTicket(customer(), "Another one", "Another general question");

        assertThat(stats.stats().open()).as("served from cache within TTL").isEqualTo(before);
        assertThat(redis.hasKey(StatsService.CACHE + "::SimpleKey []")).isTrue();
    }

    @Test
    void agentConsoleNeedsTheAgentRoleFromTheIdentityProvider() throws Exception {
        mvc.perform(get("/agent/api/queue")).andExpect(status().isUnauthorized());
        mvc.perform(get("/agent/api/queue").header("Authorization", customer())).andExpect(status().isForbidden());
        mvc.perform(get("/agent/api/queue").with(oidcLogin())).andExpect(status().isForbidden());
        mvc.perform(get("/agent/api/me").with(oidcLogin()
                        .idToken(t -> t.claim("preferred_username", "sara"))
                        .authorities(new SimpleGrantedAuthority("ROLE_AGENT"))))
                .andExpect(status().isOk());
    }

    @Test
    void sessionAuthenticatedWritesNeedCsrf() throws Exception {
        UUID id = openTicket(customer(), "CSRF check", "Testing CSRF protection");
        var agent = oidcLogin().authorities(new SimpleGrantedAuthority("ROLE_AGENT"));
        String body = "{\"body\":\"hello\",\"internal\":false}";

        mvc.perform(post("/agent/api/tickets/" + id + "/messages").with(agent)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/agent/api/tickets/" + id + "/messages").with(agent).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
    }

    private org.springframework.test.web.servlet.ResultActions patchTicket(String auth, UUID id, String body)
            throws Exception {
        return mvc.perform(patch("/agent/api/tickets/" + id).header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
