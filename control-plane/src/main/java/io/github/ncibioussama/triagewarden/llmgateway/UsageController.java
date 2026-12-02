package io.github.ncibioussama.triagewarden.llmgateway;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The token usage of the current organisation this month (admins and owners). */
@RestController
class UsageController {

	private final TokenMeter meter;

	UsageController(TokenMeter meter) {
		this.meter = meter;
	}

	@GetMapping("/api/usage")
	TokenMeter.Report usage() {
		return meter.report();
	}
}
