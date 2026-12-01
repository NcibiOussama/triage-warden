package io.github.ncibioussama.triagewarden.status;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntime;
import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntimeHealth;

@RestController
class StatusController {

	private final AgentRuntime agentRuntime;

	StatusController(AgentRuntime agentRuntime) {
		this.agentRuntime = agentRuntime;
	}

	@GetMapping("/api/status")
	StatusResponse status() {
		return new StatusResponse("up", agentRuntime.health());
	}

	record StatusResponse(String controlPlane, AgentRuntimeHealth agentRuntime) {
	}
}
