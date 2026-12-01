package io.github.ncibioussama.triagewarden.agentruntime;

/**
 * @param reachable whether the runtime answered its health check
 * @param version the version it reported, or {@code null} when unreachable
 */
public record AgentRuntimeHealth(boolean reachable, String version) {

	public static AgentRuntimeHealth unreachable() {
		return new AgentRuntimeHealth(false, null);
	}
}
