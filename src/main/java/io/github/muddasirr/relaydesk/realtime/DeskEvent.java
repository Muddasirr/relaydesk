package io.github.muddasirr.relaydesk.realtime;

import java.util.UUID;

/** Envelope for everything pushed over WebSockets. */
public record DeskEvent(String type, UUID ticketId, Object data) {}
