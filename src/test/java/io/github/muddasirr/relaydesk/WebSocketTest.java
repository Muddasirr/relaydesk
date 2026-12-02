package io.github.muddasirr.relaydesk;

import java.lang.reflect.Type;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real STOMP-over-WebSocket clients against the running server. */
class WebSocketTest extends IntegrationTest {

    @LocalServerPort int port;
    WebSocketStompClient client;

    @BeforeEach
    void setUp() {
        client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new MappingJackson2MessageConverter());
    }

    @AfterEach
    void tearDown() {
        client.stop();
    }

    @Test
    void customerReceivesPublicRepliesLiveButNeverInternalNotes() throws Exception {
        String alice = customer();
        UUID id = openTicket(alice, "Live chat", "Is anyone there?");
        StompSession session = connect(alice);
        BlockingQueue<Map<String, Object>> inbox = subscribe(session, "/topic/tickets." + id);
        Thread.sleep(300); // let the SUBSCRIBE frame register

        reply(id, "internal: VIP customer", true);
        reply(id, "Hi, I'm here!", false);

        // Events can interleave (e.g. a triage status update), so collect everything that arrives.
        java.util.List<Map<String, Object>> received = new java.util.ArrayList<>();
        received.add(nextMessage(inbox));
        Map<String, Object> more;
        while ((more = inbox.poll(1_500, TimeUnit.MILLISECONDS)) != null) {
            received.add(more);
        }
        var messages = received.stream().filter(e -> "message".equals(e.get("type"))).toList();
        assertThat(messages).hasSize(1);
        assertThat(((Map<?, ?>) messages.get(0).get("data")).get("body")).isEqualTo("Hi, I'm here!");
        assertThat(received).allSatisfy(e -> assertThat(String.valueOf(e.get("data"))).doesNotContain("VIP"));
    }

    @Test
    void customerCannotFollowSomeoneElsesTicket() throws Exception {
        UUID id = openTicket(customer(), "Private", "Mine only");
        CompletableFuture<String> error = new CompletableFuture<>();
        StompSession session = connect(customer(), error);
        subscribe(session, "/topic/tickets." + id);

        assertThat(error.get(5, TimeUnit.SECONDS)).contains("Not allowed");
    }

    @Test
    void customersCannotSubscribeToTheAgentQueue() throws Exception {
        CompletableFuture<String> error = new CompletableFuture<>();
        StompSession session = connect(customer(), error);
        subscribe(session, "/topic/queue");
        assertThat(error.get(5, TimeUnit.SECONDS)).contains("Not allowed");
    }

    @Test
    void agentsGetNewTicketsOnTheQueueTopic() throws Exception {
        StompSession session = connect(agent());
        BlockingQueue<Map<String, Object>> queue = subscribe(session, "/topic/queue");
        Thread.sleep(300);

        UUID id = openTicket(customer(), "New one", "Fresh ticket");
        Map<String, Object> event;
        do {
            event = nextMessage(queue);
        } while (!id.toString().equals(event.get("ticketId")));
        assertThat(event.get("type")).isEqualTo("ticket.opened");
    }

    @Test
    void connectingWithoutATokenIsRejected() {
        assertThatThrownBy(() -> client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(),
                new StompHeaders(), new StompSessionHandlerAdapter() {}).get(5, TimeUnit.SECONDS))
                .isNotNull();
    }

    private StompSession connect(String bearer) throws Exception {
        return connect(bearer, new CompletableFuture<>());
    }

    private StompSession connect(String bearer, CompletableFuture<String> errors) throws Exception {
        StompHeaders connect = new StompHeaders();
        connect.add("Authorization", bearer);
        return client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(), connect,
                new StompSessionHandlerAdapter() {
                    @Override
                    public void handleFrame(StompHeaders headers, Object payload) {
                        errors.complete(String.valueOf(headers.getFirst("message")));
                    }

                    @Override
                    public void handleException(StompSession s, StompCommand c, StompHeaders h, byte[] p, Throwable e) {
                        errors.complete("exception: " + e.getMessage());
                    }
                }).get(5, TimeUnit.SECONDS);
    }

    @SuppressWarnings("unchecked")
    private BlockingQueue<Map<String, Object>> subscribe(StompSession session, String destination) {
        BlockingQueue<Map<String, Object>> inbox = new LinkedBlockingQueue<>();
        session.subscribe(destination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return Map.class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                inbox.add((Map<String, Object>) payload);
            }
        });
        return inbox;
    }

    private Map<String, Object> nextMessage(BlockingQueue<Map<String, Object>> inbox) throws InterruptedException {
        Map<String, Object> m = inbox.poll(10, TimeUnit.SECONDS);
        assertThat(m).as("expected a WebSocket message").isNotNull();
        return m;
    }

    private void reply(UUID id, String body, boolean internal) throws Exception {
        mvc.perform(post("/agent/api/tickets/" + id + "/messages").header("Authorization", agent())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("body", body, "internal", internal))))
                .andExpect(status().isCreated());
    }
}
