package io.github.muddasirr.relaydesk;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.muddasirr.relaydesk.security.LocalJwtConfig;

import java.util.concurrent.atomic.AtomicInteger;

import io.github.muddasirr.relaydesk.triage.KeywordTriager;
import io.github.muddasirr.relaydesk.triage.TransientTriageException;
import io.github.muddasirr.relaydesk.triage.Triager;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.lifecycle.Startables;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real Postgres, Redis and RabbitMQ, started once and shared by the whole suite. SLAs are seconds here. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "relaydesk.sla.urgent=1s", "relaydesk.sla.high=2s", "relaydesk.sla.normal=3s", "relaydesk.sla.low=4s",
        "spring.rabbitmq.listener.simple.retry.initial-interval=100ms",
        "spring.rabbitmq.listener.simple.retry.multiplier=1",
        "spring.rabbitmq.listener.simple.retry.max-attempts=3"})
@AutoConfigureMockMvc
@AutoConfigureObservability
@Import(IntegrationTest.FaultInjection.class)
public abstract class IntegrationTest {

    /**
     * The real rule-based triager, except tickets whose subject starts with "FAIL:" throw a
     * transient error. Lets tests exercise retries and the DLQ without a second Spring context
     * (whose RabbitMQ listeners would compete for the same queues).
     */
    @TestConfiguration
    static class FaultInjection {
        static final AtomicInteger FAILED_CALLS = new AtomicInteger();

        @Bean
        @Primary
        Triager faultInjectingTriager() {
            KeywordTriager rules = new KeywordTriager();
            return (subject, body) -> {
                if (subject.startsWith("FAIL:")) {
                    FAILED_CALLS.incrementAndGet();
                    throw new TransientTriageException("injected: model overloaded", null);
                }
                return rules.triage(subject, body);
            };
        }
    }


    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    // STOMP plugin on: WebSockets in tests go through the RabbitMQ broker relay, as in production
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3-alpine")
            .withCopyToContainer(Transferable.of("[rabbitmq_stomp]."), "/etc/rabbitmq/enabled_plugins")
            .withExposedPorts(5672, 61613);

    static {
        Startables.deepStart(POSTGRES, REDIS, RABBIT).join();
    }

    @DynamicPropertySource
    static void containers(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
        r.add("spring.data.redis.host", REDIS::getHost);
        r.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        r.add("spring.rabbitmq.host", RABBIT::getHost);
        r.add("spring.rabbitmq.port", RABBIT::getAmqpPort);
        r.add("spring.rabbitmq.username", RABBIT::getAdminUsername);
        r.add("spring.rabbitmq.password", RABBIT::getAdminPassword);
        r.add("relaydesk.ws.relay.enabled", () -> "true");
        r.add("relaydesk.ws.relay.host", RABBIT::getHost);
        r.add("relaydesk.ws.relay.port", () -> RABBIT.getMappedPort(61613));
        r.add("relaydesk.ws.relay.login", RABBIT::getAdminUsername);
        r.add("relaydesk.ws.relay.passcode", RABBIT::getAdminPassword);
    }

    @Autowired protected MockMvc mvc;
    @Autowired protected ObjectMapper json;
    @Autowired private JwtEncoder encoder;

    protected String token(String subject, boolean agent) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(LocalJwtConfig.ISSUER).subject(subject)
                .issuedAt(now).expiresAt(now.plusSeconds(600))
                .claim("scope", "tickets").claim("roles", agent ? List.of("agent") : List.of())
                .build();
        return "Bearer " + encoder.encode(JwtEncoderParameters.from(claims)).getTokenValue();
    }

    protected String customer() {
        return token("cust-" + UUID.randomUUID(), false);
    }

    protected String agent() {
        return token("agent-" + UUID.randomUUID(), true);
    }

    protected UUID openTicket(String auth, String subject, String body) throws Exception {
        String res = mvc.perform(post("/api/tickets").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(java.util.Map.of("subject", subject, "body", body))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(res).get("id").asText());
    }

    protected JsonNode getJson(String auth, String url) throws Exception {
        return json.readTree(mvc.perform(get(url).header("Authorization", auth))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    protected JsonNode agentView(UUID id) throws Exception {
        return getJson(agent(), "/agent/api/tickets/" + id);
    }
}
