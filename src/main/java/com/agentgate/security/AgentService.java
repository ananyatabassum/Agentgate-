package com.agentgate.security;

import com.agentgate.domain.agent.AgentProfile;
import com.agentgate.domain.agent.AgentProfileRepository;
import com.agentgate.domain.agent.ClearanceLevel;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

@Service
public class AgentService {

    private final AgentProfileRepository agentProfileRepository;
    private final PasswordEncoder passwordEncoder;
    private final Cache<String, Optional<AgentProfile>> profileCache = Caffeine.newBuilder()
            .maximumSize(1000)
            .expireAfterWrite(Duration.ofSeconds(10))
            .build();

    public AgentService(AgentProfileRepository agentProfileRepository, PasswordEncoder passwordEncoder) {
        this.agentProfileRepository = agentProfileRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public AgentProfile registerOrUpdate(
            String agentId,
            String displayName,
            String rawSecret,
            ClearanceLevel clearanceLevel,
            Integer rateLimitPerMinute,
            Integer dailyQuota,
            Integer writeBlastRadiusPerHour,
            Boolean enabled
    ) {
        AgentProfile profile = agentProfileRepository.findByAgentId(agentId).orElseGet(AgentProfile::new);
        profile.setAgentId(agentId);
        profile.setDisplayName(displayName != null ? displayName : agentId);
        if (rawSecret != null && !rawSecret.isBlank()) {
            profile.setClientSecretEncoded(passwordEncoder.encode(rawSecret));
        } else if (profile.getClientSecretEncoded() == null) {
            profile.setClientSecretEncoded(passwordEncoder.encode("agent-secret"));
        }
        if (clearanceLevel != null) {
            profile.setClearanceLevel(clearanceLevel);
        }
        if (rateLimitPerMinute != null) {
            profile.setRateLimitPerMinute(rateLimitPerMinute);
        }
        if (dailyQuota != null) {
            profile.setDailyQuota(dailyQuota);
        }
        if (writeBlastRadiusPerHour != null) {
            profile.setWriteBlastRadiusPerHour(writeBlastRadiusPerHour);
        }
        if (enabled != null) {
            profile.setEnabled(enabled);
        }
        AgentProfile saved = agentProfileRepository.save(profile);
        profileCache.invalidate(saved.getAgentId());
        return saved;
    }

    @Transactional
    public AgentProfile setEnabled(String agentId, boolean enabled) {
        AgentProfile profile = agentProfileRepository.findByAgentId(agentId)
                .orElseThrow(() -> new IllegalArgumentException("Agent not found: " + agentId));
        profile.setEnabled(enabled);
        AgentProfile saved = agentProfileRepository.save(profile);
        profileCache.invalidate(saved.getAgentId());
        return saved;
    }

    public List<AgentProfile> findAll() {
        return agentProfileRepository.findAll();
    }

    public Optional<AgentProfile> findByAgentId(String agentId) {
        return profileCache.get(agentId, agentProfileRepository::findByAgentId);
    }
}
