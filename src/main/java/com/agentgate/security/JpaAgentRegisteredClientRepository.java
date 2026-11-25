package com.agentgate.security;

import com.agentgate.domain.agent.AgentProfile;
import com.agentgate.domain.agent.AgentProfileRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * Bridges Spring Authorization Server's RegisteredClientRepository directly to AgentProfile entities
 * so newly registered or disabled agents take effect immediately for client_credentials tokens.
 */
@Component
public class JpaAgentRegisteredClientRepository implements RegisteredClientRepository {

    private final AgentProfileRepository agentProfileRepository;

    public JpaAgentRegisteredClientRepository(AgentProfileRepository agentProfileRepository) {
        this.agentProfileRepository = agentProfileRepository;
    }

    @Override
    public void save(RegisteredClient registeredClient) {
        // Managed through AgentService / AgentProfileRepository
    }

    @Override
    public RegisteredClient findById(String id) {
        return agentProfileRepository.findByAgentId(id)
                .map(this::toRegisteredClient)
                .orElse(null);
    }

    @Override
    public RegisteredClient findByClientId(String clientId) {
        Optional<AgentProfile> profile = agentProfileRepository.findByAgentId(clientId);
        return profile.filter(AgentProfile::isEnabled)
                .map(this::toRegisteredClient)
                .orElse(null);
    }

    private RegisteredClient toRegisteredClient(AgentProfile profile) {
        return RegisteredClient.withId(profile.getAgentId())
                .clientId(profile.getAgentId())
                .clientSecret(profile.getClientSecretEncoded())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .scope("mcp:tools")
                .scope("agent:" + profile.getClearanceLevel().name().toLowerCase())
                .tokenSettings(TokenSettings.builder()
                        .accessTokenTimeToLive(Duration.ofHours(2))
                        .build())
                .build();
    }
}
