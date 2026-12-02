package io.github.muddasirr.relaydesk.security;

import org.springframework.security.core.Authentication;

public final class Roles {

    public static final String AGENT = "ROLE_AGENT";
    public static final String CUSTOMER_SCOPE = "SCOPE_tickets";

    private Roles() {}

    public static boolean isAgent(Authentication auth) {
        return auth != null && auth.getAuthorities().stream().anyMatch(a -> AGENT.equals(a.getAuthority()));
    }
}
