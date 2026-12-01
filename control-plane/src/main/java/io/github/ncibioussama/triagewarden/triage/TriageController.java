package io.github.ncibioussama.triagewarden.triage;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import io.github.ncibioussama.triagewarden.triage.TriageResult.TriageView;
import io.github.ncibioussama.triagewarden.triage.TriageService.TriageException;

@RestController
class TriageController {

	private final TriageService service;

	TriageController(TriageService service) {
		this.service = service;
	}

	/** @param language the language of the console, for the reason */
	record TriageOptions(String language) {
	}

	@PostMapping("/api/findings/{id}/triage")
	TriageView triage(@PathVariable UUID id, @RequestBody(required = false) TriageOptions options) {
		return service.triage(id, options == null ? null : options.language());
	}

	@GetMapping("/api/scans/{scanId}/triage")
	List<TriageView> ofScan(@PathVariable UUID scanId) {
		return service.ofScan(scanId);
	}

	@ExceptionHandler(TriageException.class)
	ResponseEntity<Map<String, String>> failed(TriageException ex) {
		return ResponseEntity.status(ex.status()).body(Map.of("code", ex.code()));
	}
}
