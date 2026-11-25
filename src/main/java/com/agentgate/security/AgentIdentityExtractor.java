package com.agentgate.security;

import com.agentgate.domain.agent.AgentProfile;
import com.agentgate.domain.agent.AgentProfileRepository;
import com.agentgate.domain.agent.ClearanceLevel;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Extracts agentId from OAuth2 JWT and optional endUserId from JWT claim (`end_user_id`)
 * or signed/delegated HTTP header (`X-End-User-Id`).
 */
@Component
public class AgentIdentityExtractor {

    public static final String HEADER_END_USER_ID = "X-End-User-Id";
    public static final String HEADER_END_USER_SIGNATURE = "X-End-User-Signature";
    private static final String HMAC_SECRET = "agentgate-enduser-delegation-hmac-key";

    private final AgentProfileRepository agentProfileRepository;

    public AgentIdentityExtractor(AgentProfileRepository agentProfileRepository) {
        this.agentProfileRepository = agentProfileRepository;
    }

    public AgentIdentity extract(Authentication authentication, HttpServletRequest request) {
        String agentId = "anonymous";
        String endUserId = null;
        ClearanceLevel clearanceLevel = ClearanceLevel.RESTRICTED;
        Set<String> scopes = Set.of();

        if (authentication instanceof JwtAuthenticationToken jwtAuth) {
            Jwt jwt = jwtAuth.getToken();
            agentId = firstNonBlank(jwt.getClaimAsString("agent_id"), jwt.getClaimAsString("client_id"), jwt.getSubject());
            endUserId = firstNonBlank(jwt.getClaimAsString("end_user_id"), jwt.getClaimAsString("endUserId"));
            scopes = jwtAuth.getAuthorities().stream()
                    .map(a -> a.getAuthority())
                    .collect(Collectors.toSet());
        } else if (authentication != null && authentication.getName() != null) {
            agentId = authentication.getName();
        }

        if (endUserId == null && request != null) {
            String headerUser = request.getHeader(HEADER_END_USER_ID);
            if (headerUser != null && !headerUser.isBlank()) {
                String sig = request.getHeader(HEADER_END_USER_SIGNATURE);
                if (sig == null || sig.isBlank() || verifyHmac(agentId, headerUser.trim(), sig.trim())) {
                    endUserId = headerUser.trim();
                } else {
                    throw new SecurityException("Invalid X-End-User-Signature for delegated end user");
                }
            }
        }

        Optional<AgentProfile> profile = agentProfileRepository.findByAgentId(agentId);
        if (profile.isPresent()) {
            clearanceLevel = profile.get().getClearanceLevel();
        }

        return new AgentIdentity(agentId, endUserId, clearanceLevel, scopes);
    }

    public static String signEndUserHeader(String agentId, String endUserId) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(HMAC_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal((agentId + ":" + endUserId).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(raw);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign end-user header", ex);
        }
    }

    private boolean verifyHmac(String agentId, String endUserId, String providedHex) {
        String expected = signEndUserHeader(agentId, endUserId);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                providedHex.toLowerCase().getBytes(StandardCharsets.UTF_8));
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }
}
