package io.github.muddasirr.relaydesk.realtime;

import io.github.muddasirr.relaydesk.DeskProperties;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.socket.messaging.StompSubProtocolErrorHandler;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final DeskProperties.Ws ws;
    private final StompAuthInterceptor auth;

    public WebSocketConfig(DeskProperties props, StompAuthInterceptor auth) {
        this.ws = props.ws();
        this.auth = auth;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // Origin allow-list: agents authenticate with a session cookie, which browsers would
        // otherwise attach to a WebSocket opened by any site (cross-site WebSocket hijacking).
        registry.addEndpoint("/ws").setAllowedOriginPatterns(ws.allowedOrigins().toArray(String[]::new));
        registry.setErrorHandler(new StompSubProtocolErrorHandler() {
            // Send the client the actual reason ("Not allowed to subscribe to ...") instead of
            // Spring's generic "Failed to send message to ExecutorSubscribableChannel".
            @Override
            public Message<byte[]> handleClientMessageProcessingError(Message<byte[]> clientMessage, Throwable ex) {
                Throwable cause = NestedExceptionUtils.getMostSpecificCause(ex);
                if (cause instanceof AccessDeniedException) {
                    StompHeaderAccessor error = StompHeaderAccessor.create(StompCommand.ERROR);
                    error.setMessage(cause.getMessage());
                    error.setLeaveMutable(true);
                    return MessageBuilder.createMessage(new byte[0], error.getMessageHeaders());
                }
                return super.handleClientMessageProcessingError(clientMessage, ex);
            }
        });
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        if (ws.relay().enabled()) {
            // RabbitMQ STOMP plugin as the broker: a message published on any replica reaches
            // subscribers connected to every other replica.
            registry.enableStompBrokerRelay("/topic")
                    .setRelayHost(ws.relay().host()).setRelayPort(ws.relay().port())
                    .setClientLogin(ws.relay().login()).setClientPasscode(ws.relay().passcode())
                    .setSystemLogin(ws.relay().login()).setSystemPasscode(ws.relay().passcode());
        } else {
            registry.enableSimpleBroker("/topic");
        }
        registry.setApplicationDestinationPrefixes("/app");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(auth);
    }
}
