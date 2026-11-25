package com.agentgate.web;

import com.agentgate.domain.killswitch.KillSwitchRule;
import com.agentgate.domain.killswitch.KillSwitchScope;
import com.agentgate.domain.killswitch.KillSwitchService;
import com.agentgate.domain.policy.PolicyRule;
import com.agentgate.gateway.policy.PolicyManagementService;
import com.agentgate.gateway.policy.PolicyPlaygroundService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/admin")
public class PolicyAdminController {

    private final PolicyManagementService policyManagementService;
    private final PolicyPlaygroundService playgroundService;
    private final KillSwitchService killSwitchService;

    public PolicyAdminController(
            PolicyManagementService policyManagementService,
            PolicyPlaygroundService playgroundService,
            KillSwitchService killSwitchService
    ) {
        this.policyManagementService = policyManagementService;
        this.playgroundService = playgroundService;
        this.killSwitchService = killSwitchService;
    }

    public record KillSwitchRequest(
            KillSwitchScope scope,
            String targetValue,
            String reason
    ) {
    }

    @GetMapping("/policies")
    public List<PolicyRule> listPolicies() {
        return policyManagementService.listAllRules();
    }

    @PostMapping("/policies")
    public ResponseEntity<PolicyRule> upsertPolicy(
            @RequestBody PolicyManagementService.UpsertRuleCommand cmd,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : "admin";
        return ResponseEntity.ok(policyManagementService.upsertRule(cmd, actor));
    }

    @DeleteMapping("/policies/{ruleId}")
    public ResponseEntity<Void> deactivatePolicy(
            @PathVariable String ruleId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : "admin";
        policyManagementService.deactivateRule(ruleId, actor);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/playground/evaluate")
    public ResponseEntity<PolicyPlaygroundService.PlaygroundResponse> evaluatePlayground(
            @RequestBody PolicyPlaygroundService.PlaygroundRequest request
    ) {
        return ResponseEntity.ok(playgroundService.simulate(request));
    }

    @GetMapping("/kill-switch")
    public List<KillSwitchRule> listActiveKillSwitches() {
        return killSwitchService.findActive();
    }

    @PostMapping("/kill-switch")
    public ResponseEntity<KillSwitchRule> activateKillSwitch(
            @RequestBody KillSwitchRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : "admin";
        return ResponseEntity.ok(killSwitchService.activate(request.scope(), request.targetValue(), request.reason(), actor));
    }

    @PostMapping("/kill-switch/{id}/deactivate")
    public ResponseEntity<Void> deactivateKillSwitch(@PathVariable Long id) {
        killSwitchService.deactivate(id);
        return ResponseEntity.noContent().build();
    }
}
