package com.agentgate.gateway.guard;

import com.agentgate.gateway.command.ToolInvocationResult;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Executes all registered PreCallGuard and PostCallGuard beans in @Order sequence.
 * Adding a new guard only requires declaring a new @Component implementing PreCallGuard or PostCallGuard.
 */
@Component
public class GuardChain {

    private final List<PreCallGuard> preCallGuards;
    private final List<PostCallGuard> postCallGuards;

    public GuardChain(List<PreCallGuard> preCallGuards, List<PostCallGuard> postCallGuards) {
        this.preCallGuards = preCallGuards;
        this.postCallGuards = postCallGuards;
    }

    public void runPreCall(GuardContext context) {
        for (PreCallGuard guard : preCallGuards) {
            guard.check(context);
            if (context.isShortCircuited()) {
                return;
            }
        }
    }

    public ToolInvocationResult runPostCall(GuardContext context, ToolInvocationResult result) {
        ToolInvocationResult current = result;
        for (PostCallGuard guard : postCallGuards) {
            current = guard.process(context, current);
        }
        return current;
    }
}
