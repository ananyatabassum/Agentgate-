package com.agentgate.gateway.guard;

import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.command.ToolInvocationResult;

import java.util.ArrayList;
import java.util.List;

/**
 * Mutable execution context flowing through PreCallGuard and PostCallGuard beans.
 */
public class GuardContext {

    private final ToolCallCommand command;
    private final RegisteredTool tool;
    private final boolean dryRunSimulation;
    private final List<GuardStepTrace> traces = new ArrayList<>();
    private ToolInvocationResult shortCircuitResult;

    public GuardContext(ToolCallCommand command, RegisteredTool tool, boolean dryRunSimulation) {
        this.command = command;
        this.tool = tool;
        this.dryRunSimulation = dryRunSimulation;
    }

    public ToolCallCommand getCommand() {
        return command;
    }

    public RegisteredTool getTool() {
        return tool;
    }

    public boolean isDryRunSimulation() {
        return dryRunSimulation;
    }

    public List<GuardStepTrace> getTraces() {
        return traces;
    }

    public void addTrace(String guardName, boolean passed, String detail) {
        this.traces.add(new GuardStepTrace(guardName, passed, detail));
    }

    public ToolInvocationResult getShortCircuitResult() {
        return shortCircuitResult;
    }

    public void shortCircuit(ToolInvocationResult result) {
        this.shortCircuitResult = result;
    }

    public boolean isShortCircuited() {
        return shortCircuitResult != null;
    }
}
