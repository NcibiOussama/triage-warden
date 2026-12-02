package io.github.ncibioussama.triagewarden.activity;

import java.util.List;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.github.ncibioussama.triagewarden.activity.JpaActivityLog.ActivityView;

@RestController
class ActivityController {

	private final JpaActivityLog log;

	ActivityController(JpaActivityLog log) {
		this.log = log;
	}

	/**
	 * The events of a report after the given id. The console polls with the
	 * id of the last event it has, so each call returns only what is new.
	 */
	@GetMapping("/api/scans/{scanId}/activity")
	List<ActivityView> read(@PathVariable UUID scanId, @RequestParam(defaultValue = "0") long after) {
		return log.read(scanId, Math.max(after, 0));
	}
}
