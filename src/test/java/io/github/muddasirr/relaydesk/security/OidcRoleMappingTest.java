package io.github.muddasirr.relaydesk.security;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;


import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;

import static org.assertj.core.api.Assertions.assertThat;

class OidcRoleMappingTest {

    @Test
    void mapsKeycloakRealmRolesToSpringRoles() {
        var idToken = new OidcIdToken("t", Instant.now(), Instant.now().plusSeconds(60),
                Map.of("sub", "sara", "realm_access", Map.of("roles", List.of("agent", "offline_access"))));
        var mapped = new SecurityConfig().oidcRolesMapper().mapAuthorities(Set.of(new OidcUserAuthority(idToken)));

        assertThat(mapped.stream().map(GrantedAuthority::getAuthority))
                .contains("ROLE_AGENT", "ROLE_OFFLINE_ACCESS");
    }

    @Test
    void usersWithoutTheRoleGetNoAgentAuthority() {
        var idToken = new OidcIdToken("t", Instant.now(), Instant.now().plusSeconds(60), Map.of("sub", "bob"));
        var mapped = new SecurityConfig().oidcRolesMapper().mapAuthorities(Set.of(new OidcUserAuthority(idToken)));

        assertThat(mapped.stream().map(GrantedAuthority::getAuthority)).doesNotContain("ROLE_AGENT");
    }
}
