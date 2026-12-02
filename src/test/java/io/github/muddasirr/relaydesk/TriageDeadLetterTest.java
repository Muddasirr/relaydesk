package io.github.muddasirr.relaydesk;

import java.util.UUID;

import io.github.muddasirr.relaydesk.messaging.Messages;
import io.github.muddasirr.relaydesk.messaging.RabbitTopology;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

class TriageDeadLetterTest extends IntegrationTest {

    @Autowired RabbitTemplate rabbit;

    @Test
    void triageThatKeepsFailingIsRetriedThenDeadLettered() throws Exception {
        int before = FaultInjection.FAILED_CALLS.get();
        UUID id = openTicket(customer(), "FAIL: anything", "The model is overloaded right now");

        Object dead = null;
        long deadline = System.currentTimeMillis() + 20_000;
        while (dead == null && System.currentTimeMillis() < deadline) {
            Object msg = rabbit.receiveAndConvert(RabbitTopology.TRIAGE_DLQ, 1_000);
            if (msg instanceof Messages.TriageRequest r && r.ticketId().equals(id)) {
                dead = msg;
            }
        }
        assertThat(dead).as("message parked in the DLQ").isNotNull();
        assertThat(FaultInjection.FAILED_CALLS.get() - before).as("attempts before giving up").isEqualTo(3);
        assertThat(agentView(id).get("triageStatus").asText()).isEqualTo("PENDING");
    }
}
