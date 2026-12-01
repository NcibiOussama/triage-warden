package io.github.ncibioussama.triagewarden.status;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntime;
import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntimeHealth;

class StatusControllerTests {

	@Test
	void reportsTheAgentRuntimeHealth() {
		var controller = new StatusController(runtime(new AgentRuntimeHealth(true, "0.1.0")));

		var status = controller.status();

		assertThat(status.controlPlane()).isEqualTo("up");
		assertThat(status.agentRuntime()).isEqualTo(new AgentRuntimeHealth(true, "0.1.0"));
	}

	@Test
	void staysUpWhenTheAgentRuntimeIsDown() {
		var controller = new StatusController(runtime(AgentRuntimeHealth.unreachable()));

		var status = controller.status();

		assertThat(status.controlPlane()).isEqualTo("up");
		assertThat(status.agentRuntime().reachable()).isFalse();
	}

	private static AgentRuntime runtime(AgentRuntimeHealth health) {
		return new AgentRuntime() {
			@Override
			public AgentRuntimeHealth health() {
				return health;
			}

			@Override
			public TriageAnswer triage(TriageRequest request) {
				throw new UnsupportedOperationException();
			}
		};
	}
}
