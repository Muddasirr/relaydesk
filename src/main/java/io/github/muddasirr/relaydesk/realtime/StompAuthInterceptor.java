package io.github.muddasirr.relaydesk.realtime;

import java.security.Principal;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.muddasirr.relaydesk.security.Roles;
import io.github.muddasirr.relaydesk.ticket.TicketService;

import org.springframework.core.convert.converter.Converter;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;

/**
 * Authenticates and authorises STOMP frames.
 * <ul>
 *   <li>CONNECT: customers (and API clients) send {@code Authorization: Bearer <jwt>} as a STOMP
 *       header; browser agents are already authenticated by their OIDC session from the handshake.</li>
 *   <li>SUBSCRIBE: checked per destination. A customer can only follow their own tickets; the queue
 *       and internal-note topics are agents only.</li>
 *   <li>SEND: rejected. Clients write through the REST API, which validates and persists first.</li>
 * </ul>
 */
@Component
public class StompAuthInterceptor implements ChannelInterceptor {

    private static final Pattern TICKET_TOPIC = Pattern.compile("^/topic/tickets\\.([0-9a-f-]{36})(\\.internal)?$");

    private final JwtDecoder jwtDecoder;
    private final Converter<Jwt, AbstractAuthenticationToken> jwtConverter;
    private final TicketService tickets;

    public StompAuthInterceptor(JwtDecoder jwtDecoder, Converter<Jwt, AbstractAuthenticationToken> jwtConverter,
                                TicketService tickets) {
        this.jwtDecoder = jwtDecoder;
        this.jwtConverter = jwtConverter;
        this.tickets = tickets;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        StompCommand command = accessor.getCommand();
        if (command == StompCommand.CONNECT) {
            String header = accessor.getFirstNativeHeader("Authorization");
            if (header != null && header.startsWith("Bearer ")) {
                try {
                    accessor.setUser(jwtConverter.convert(jwtDecoder.decode(header.substring(7))));
                } catch (JwtException e) {
                    throw new AccessDeniedException("Invalid token");
                }
            }
            if (!authenticated(accessor.getUser())) {
                throw new AccessDeniedException("Authentication required");
            }
        } else if (command == StompCommand.SUBSCRIBE) {
            authorizeSubscription(accessor.getUser(), accessor.getDestination());
        } else if (command == StompCommand.SEND) {
            throw new AccessDeniedException("Use the REST API to send messages");
        }
        return message;
    }

    private void authorizeSubscription(Principal user, String destination) {
        if (!authenticated(user) || destination == null) {
            throw new AccessDeniedException("Not allowed");
        }
        boolean agent = Roles.isAgent((Authentication) user);
        if (destination.equals("/topic/queue")) {
            if (agent) return;
        } else {
            Matcher m = TICKET_TOPIC.matcher(destination);
            if (m.matches()) {
                boolean internal = m.group(2) != null;
                if (agent || (!internal && tickets.isOwner(UUID.fromString(m.group(1)), user.getName()))) {
                    return;
                }
            }
        }
        throw new AccessDeniedException("Not allowed to subscribe to " + destination);
    }

    private static boolean authenticated(Principal user) {
        return user instanceof Authentication a && a.isAuthenticated();
    }
}
