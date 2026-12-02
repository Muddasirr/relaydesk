package io.github.muddasirr.relaydesk;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import io.github.muddasirr.relaydesk.ticket.TicketService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** SLA timers are RabbitMQ TTL queues dead-lettering into the check queue. Test SLAs are seconds long. */
class SlaTest extends IntegrationTest {

    @Autowired TicketService tickets;

    @Test
    void unansweredTicketBreachesAndEscalates() throws Exception {
        UUID id = openTicket(customer(), "Question about exports", "Which formats can I export reports in?");

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            var t = agentView(id);
            assertThat(t.get("slaBreached").asBoolean()).isTrue();
            assertThat(t.get("priority").asText()).isEqualTo("HIGH"); // NORMAL escalated one step
        });
    }

    @Test
    void answeredTicketDoesNotBreach() throws Exception {
        UUID id = openTicket(customer(), "Question about invoices", "Where can I download old invoices?");
        mvc.perform(post("/agent/api/tickets/" + id + "/messages").header("Authorization", agent())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Under Billing > History.\",\"internal\":false}"))
                .andExpect(status().isCreated());

        Thread.sleep(5_000); // past the NORMAL SLA (3s)
        var t = agentView(id);
        assertThat(t.get("slaBreached").asBoolean()).isFalse();
        assertThat(t.get("firstResponseAt").isNull()).isFalse();
    }

    @Test
    void reprioritisingMakesTheOldTimerStale() throws Exception {
        UUID id = openTicket(customer(), "Question about seats", "How do I add seats to my plan?");
        await().atMost(Duration.ofSeconds(20)).until(() -> !"PENDING".equals(agentView(id).get("triageStatus").asText()));
        var before = agentView(id);
        Instant oldDue = Instant.parse(before.get("slaDueAt").asText());

        mvc.perform(patch("/agent/api/tickets/" + id).header("Authorization", agent())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":%d,\"priority\":\"LOW\"}".formatted(before.get("version").asLong())))
                .andExpect(status().isOk());

        assertThat(tickets.checkSla(id, oldDue)).as("timer for the old due date is ignored").isFalse();
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            var t = agentView(id);
            assertThat(t.get("slaBreached").asBoolean()).isTrue();
            assertThat(t.get("priority").asText()).isEqualTo("NORMAL"); // LOW escalated one step
        });
    }
}
