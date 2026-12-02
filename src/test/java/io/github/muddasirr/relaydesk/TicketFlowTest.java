package io.github.muddasirr.relaydesk;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TicketFlowTest extends IntegrationTest {

    @Test
    void ticketsAreTriagedAsynchronously() throws Exception {
        UUID refund = openTicket(customer(), "Refund request", "I was charged twice for my subscription this month.");
        UUID outage = openTicket(customer(), "Dashboard is down", "Production outage: nobody on our team can load anything.");

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            var r = agentView(refund);
            assertThat(r.get("triageStatus").asText()).isEqualTo("DONE");
            assertThat(r.get("category").asText()).isEqualTo("BILLING");
            assertThat(r.get("priority").asText()).isEqualTo("NORMAL");
            var o = agentView(outage);
            assertThat(o.get("triageStatus").asText()).isEqualTo("DONE");
            assertThat(o.get("priority").asText()).isEqualTo("URGENT");
        });
        // URGENT gets the URGENT SLA (1s in tests), measured from re-prioritisation
        var o = agentView(outage);
        assertThat(Duration.between(Instant.parse(o.get("createdAt").asText()), Instant.parse(o.get("slaDueAt").asText())))
                .isLessThan(Duration.ofSeconds(3));
    }

    @Test
    void customersOnlySeeTheirOwnTicketsAndNeverInternalNotes() throws Exception {
        String alice = customer();
        UUID id = openTicket(alice, "Export question", "How do I export my data as CSV?");
        String agent = agent();

        reply(agent, id, "Checked logs, customer is on the legacy plan", true);
        reply(agent, id, "Hi! Go to Settings > Export and pick CSV.", false);

        var view = getJson(alice, "/api/tickets/" + id);
        assertThat(view.get("messages")).hasSize(1);
        assertThat(view.get("messages").get(0).get("body").asText()).startsWith("Hi!");
        assertThat(view.has("aiSuggestedReply")).isFalse();
        assertThat(view.get("status").asText()).isEqualTo("PENDING");

        mvc.perform(get("/api/tickets/" + id).header("Authorization", customer())).andExpect(status().isNotFound());
        assertThat(agentView(id).get("messages")).hasSize(2);
    }

    @Test
    void customerReplyReopensTicket() throws Exception {
        String alice = customer();
        UUID id = openTicket(alice, "Invoice address", "Please change the address on my invoices.");
        reply(agent(), id, "Done! Anything else?", false);
        assertThat(getJson(alice, "/api/tickets/" + id).get("status").asText()).isEqualTo("PENDING");

        mvc.perform(post("/api/tickets/" + id + "/messages").header("Authorization", alice)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"Actually, one more thing\"}"))
                .andExpect(status().isCreated());
        assertThat(getJson(alice, "/api/tickets/" + id).get("status").asText()).isEqualTo("OPEN");
    }

    @Test
    void validatesInput() throws Exception {
        mvc.perform(post("/api/tickets").header("Authorization", customer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"subject\":\"\",\"body\":\"x\"}"))
                .andExpect(status().isBadRequest());
    }

    private void reply(String agent, UUID id, String body, boolean internal) throws Exception {
        mvc.perform(post("/agent/api/tickets/" + id + "/messages").header("Authorization", agent)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(java.util.Map.of("body", body, "internal", internal))))
                .andExpect(status().isCreated());
    }
}
