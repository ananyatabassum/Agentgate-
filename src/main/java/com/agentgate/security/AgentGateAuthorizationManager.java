package com.agentgate.security;

import com.agentgate.domain.agent.AgentProfile;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * Custom AuthorizationManager enforcing that the authenticated JWT belongs to an active, enabled AgentProfile.
 * Disabled agent tokens are rejected immediately even before token expiry (QA1).
 */
@Component
public class AgentGateAuthorizationManager implements AuthorizationManager<RequestAuthorizationContext> {

    private final AgentService agentService;

    public AgentGateAuthorizationManager(AgentService agentService) {
        this.agentService = agentService;
    }

    @Override
    @SuppressWarnings("deprecation")
    public AuthorizationDecision check(Supplier<Authentication> authenticationSupplier, RequestAuthorizationContext context) {
        Authentication authentication = authenticationSupplier.get();
        if (authentication == null || !authentication.isAuthenticated()) {
            return new AuthorizationDecision(false);
        }
        if (authentication instanceof JwtAuthenticationToken jwtAuth) {
            Jwt jwt = jwtAuth.getToken();
            String agentId = jwt.getClaimAsString("agent_id");
            if (agentId == null || agentId.isBlank()) {
                agentId = jwt.getSubject();
            }
            if (agentId == null || agentId.isBlank()) {
                return new AuthorizationDecision(false);
            }
            Optional<AgentProfile> profile = agentService.findByAgentId(agentId);
            boolean permitted = profile.map(AgentProfile::isEnabled).orElse(false);
            return new AuthorizationDecision(permitted);
        }
        return new AuthorizationDecision(false);
    }
}
