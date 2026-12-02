package io.github.muddasirr.relaydesk;

import java.time.Duration;
import java.util.List;

import io.github.muddasirr.relaydesk.ticket.Priority;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "relaydesk")
public record DeskProperties(@DefaultValue Sla sla, @DefaultValue Triage triage,
                             @DefaultValue Security security, @DefaultValue Ws ws) {

    /** Time to first agent response, per priority. */
    public record Sla(@DefaultValue("15m") Duration urgent, @DefaultValue("1h") Duration high,
                      @DefaultValue("4h") Duration normal, @DefaultValue("24h") Duration low) {
        public Duration of(Priority p) {
            return switch (p) {
                case URGENT -> urgent;
                case HIGH -> high;
                case NORMAL -> normal;
                case LOW -> low;
            };
        }
    }

    public record Triage(@DefaultValue("claude-opus-5-5") String model,
                         @DefaultValue("") String anthropicApiKey) {}

    public record Security(@DefaultValue("false") boolean devTokens) {}

    public record Ws(@DefaultValue("http://localhost:*") List<String> allowedOrigins, @DefaultValue Relay relay) {}

    /** Use RabbitMQ's STOMP plugin as the broker, so WebSocket fan-out works across many app replicas. */
    public record Relay(@DefaultValue("false") boolean enabled, @DefaultValue("localhost") String host,
                        @DefaultValue("61613") int port, @DefaultValue("guest") String login,
                        @DefaultValue("guest") String passcode) {}
}
