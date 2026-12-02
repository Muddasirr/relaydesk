package io.github.muddasirr.relaydesk.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.authority.mapping.GrantedAuthoritiesMapper;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Two kinds of users, two filter chains.
 * <ul>
 *   <li><b>Customers</b> ({@code /api/**}): stateless OAuth2 resource server. JWT with scope {@code tickets}.</li>
 *   <li><b>Agents</b> ({@code /agent/**}): browser login with <b>OpenID Connect</b> (Keycloak, Okta, Google
 *       Workspace...) and a server-side session with cookie CSRF protection. Bearer JWTs carrying
 *       {@code roles: [agent]} are also accepted for tooling; those requests skip CSRF since they
 *       carry no cookie.</li>
 * </ul>
 */
@Configuration
public class SecurityConfig {

    @Bean
    @Order(1)
    SecurityFilterChain customerApi(HttpSecurity http, Converter<Jwt, AbstractAuthenticationToken> jwtConverter)
            throws Exception {
        http.securityMatcher("/api/**", "/dev/token")
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/dev/token").permitAll()
                .anyRequest().hasAuthority(Roles.CUSTOMER_SCOPE))
            .oauth2ResourceServer(o -> o.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtConverter)));
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain agentsAndRest(HttpSecurity http, Converter<Jwt, AbstractAuthenticationToken> jwtConverter,
                                      GrantedAuthoritiesMapper oidcRoles) throws Exception {
        RequestMatcher bearer = request -> {
            String h = request.getHeader("Authorization");
            return h != null && h.startsWith("Bearer ");
        };
        RequestMatcher agentApi = request -> request.getRequestURI().startsWith("/agent/api/");
        http.authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health/**", "/actuator/prometheus", "/actuator/info").permitAll()
                .requestMatchers("/ws/**", "/error", "/oauth2/jwks").permitAll() // STOMP frames are authorised in StompAuthInterceptor
                .requestMatchers("/agent/**").hasAuthority(Roles.AGENT)
                .anyRequest().authenticated())
            .oauth2Login(login -> login.userInfoEndpoint(u -> u.userAuthoritiesMapper(oidcRoles)))
            .oauth2ResourceServer(o -> o.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtConverter)))
            .csrf(csrf -> csrf
                .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                .ignoringRequestMatchers(bearer)
                .ignoringRequestMatchers("/ws/**"))
            .exceptionHandling(e -> e.defaultAuthenticationEntryPointFor(
                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), agentApi))
            .logout(Customizer.withDefaults());
        return http.build();
    }

    /** JWT authorities: {@code scope} claim as SCOPE_*, plus a {@code roles} claim as ROLE_*. */
    @Bean
    Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter();
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        return jwt -> {
            Collection<GrantedAuthority> authorities = new ArrayList<>(scopes.convert(jwt));
            authorities.addAll(roles.convert(jwt).stream()
                    .map(a -> (GrantedAuthority) new SimpleGrantedAuthority(a.getAuthority().toUpperCase()))
                    .toList());
            return new JwtAuthenticationToken(jwt, authorities, jwt.getSubject());
        };
    }

    /**
     * Map IdP roles to ROLE_*: a flat {@code roles} claim, or Keycloak's {@code realm_access.roles}.
     * Only users the IdP marks as {@code agent} get into the agent console.
     */
    @Bean
    GrantedAuthoritiesMapper oidcRolesMapper() {
        return authorities -> {
            Set<GrantedAuthority> mapped = new HashSet<>(authorities);
            for (GrantedAuthority authority : authorities) {
                if (authority instanceof OidcUserAuthority oidc) {
                    Map<String, Object> claims = oidc.getIdToken().getClaims();
                    List<?> roles = claims.get("roles") instanceof List<?> l ? l
                            : claims.get("realm_access") instanceof Map<?, ?> realm && realm.get("roles") instanceof List<?> r ? r
                            : List.of();
                    roles.forEach(role -> mapped.add(new SimpleGrantedAuthority("ROLE_" + role.toString().toUpperCase())));
                }
            }
            return mapped;
        };
    }
}
