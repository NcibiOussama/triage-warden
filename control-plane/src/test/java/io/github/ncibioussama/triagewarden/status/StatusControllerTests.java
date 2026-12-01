package io.github.ncibioussama.triagewarden.status;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntimeHealth;

class StatusControllerTests {

	@Test
	void reportsTheAgentRuntimeHealth() {
		var controller = new StatusController(() -> new AgentRuntimeHealth(true, "0.1.0"));

		var status = controller.status();

		assertThat(status.controlPlane()).isEqualTo("up");
		assertThat(status.agentRuntime()).isEqualTo(new AgentRuntimeHealth(true, "0.1.0"));
	}

	@Test
	void staysUpWhenTheAgentRuntimeIsDown() {
		var controller = new StatusController(AgentRuntimeHealth::unreachable);

		var status = controller.status();

		assertThat(status.controlPlane()).isEqualTo("up");
		assertThat(status.agentRuntime().reachable()).isFalse();
	}
}
