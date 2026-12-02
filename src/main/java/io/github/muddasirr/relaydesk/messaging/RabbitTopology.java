package io.github.muddasirr.relaydesk.messaging;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.muddasirr.relaydesk.DeskProperties;
import io.github.muddasirr.relaydesk.ticket.Priority;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarable;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * <pre>
 * desk (direct) --triage--------------> desk.triage --(rejected after retries)--> desk.dlx --> desk.triage.dlq
 *               --sla.wait.urgent-----> desk.sla.wait.urgent (TTL 15m) --expired--+
 *               --sla.wait.high-------> desk.sla.wait.high   (TTL 1h)  --expired--+--> desk --sla.check--> desk.sla.check
 *               --sla.wait.normal/low-> ...                                       |
 * </pre>
 *
 * SLA timers are delayed messages built from TTL + dead-lettering, with no plugin needed. There is
 * one wait queue per priority because RabbitMQ only expires messages at the head of a queue: with
 * mixed TTLs in one queue, a 24h timer at the head would hold back a 15-minute one behind it.
 * With a fixed TTL per queue, messages expire in arrival order.
 */
@Configuration
public class RabbitTopology {

    public static final String EXCHANGE = "desk";
    public static final String DLX = "desk.dlx";
    public static final String TRIAGE = "desk.triage";
    public static final String TRIAGE_DLQ = "desk.triage.dlq";
    public static final String SLA_CHECK = "desk.sla.check";

    public static String slaWaitKey(Priority p) {
        return "sla.wait." + p.name().toLowerCase();
    }

    @Bean
    MessageConverter jsonMessageConverter(ObjectMapper mapper) {
        // Only our own message types may be instantiated from the __TypeId__ header.
        return new Jackson2JsonMessageConverter(mapper, "io.github.muddasirr.relaydesk.messaging");
    }

    @Bean
    Declarables deskTopology(DeskProperties props) {
        DirectExchange desk = new DirectExchange(EXCHANGE);
        DirectExchange dlx = new DirectExchange(DLX);
        Queue triage = QueueBuilder.durable(TRIAGE).deadLetterExchange(DLX).deadLetterRoutingKey("triage.dead").build();
        Queue triageDlq = QueueBuilder.durable(TRIAGE_DLQ).build();
        Queue slaCheck = QueueBuilder.durable(SLA_CHECK).build();

        List<Declarable> all = new ArrayList<>(List.of(desk, dlx, triage, triageDlq, slaCheck,
                BindingBuilder.bind(triage).to(desk).with("triage"),
                BindingBuilder.bind(triageDlq).to(dlx).with("triage.dead"),
                BindingBuilder.bind(slaCheck).to(desk).with("sla.check")));
        for (Priority p : Priority.values()) {
            Queue wait = QueueBuilder.durable("desk." + slaWaitKey(p))
                    .ttl((int) props.sla().of(p).toMillis())
                    .deadLetterExchange(EXCHANGE)
                    .deadLetterRoutingKey("sla.check")
                    .build();
            Binding binding = BindingBuilder.bind(wait).to(desk).with(slaWaitKey(p));
            all.add(wait);
            all.add(binding);
        }
        return new Declarables(all);
    }
}
