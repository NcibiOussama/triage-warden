package io.github.ncibioussama.triagewarden.agentruntime;

/** The Python agent runtime, as the rest of the control plane sees it. */
public interface AgentRuntime {

	/** Never throws: an unreachable runtime is reported, not raised. */
	AgentRuntimeHealth health();
}
