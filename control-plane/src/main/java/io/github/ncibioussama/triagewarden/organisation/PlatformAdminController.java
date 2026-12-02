package io.github.ncibioussama.triagewarden.organisation;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import io.github.ncibioussama.triagewarden.organisation.PlatformAdminService.OrganisationUsage;
import io.github.ncibioussama.triagewarden.organisation.PlatformAdminService.PlatformSummary;

/**
 * The platform admin console. Only for the "platform-admin" role
 * (identity.SecurityConfig); it gives no organisation role.
 */
@RestController
class PlatformAdminController {

	private final PlatformAdminService service;

	PlatformAdminController(PlatformAdminService service) {
		this.service = service;
	}

	@GetMapping("/api/platform/summary")
	PlatformSummary summary() {
		return service.summary();
	}

	@GetMapping("/api/platform/organisations")
	List<OrganisationUsage> organisations() {
		return service.organisations();
	}

	@PostMapping("/api/platform/organisations/{id}/suspend")
	OrganisationUsage suspend(@PathVariable UUID id, Authentication admin) {
		return service.suspend(id, admin);
	}

	@PostMapping("/api/platform/organisations/{id}/resume")
	OrganisationUsage resume(@PathVariable UUID id, Authentication admin) {
		return service.resume(id, admin);
	}

	record LimitRequest(Long monthlyTokens) {
	}

	/** {"monthlyTokens": 500000}, or null to go back to the default limit. */
	@PutMapping("/api/platform/organisations/{id}/limit")
	OrganisationUsage setLimit(@PathVariable UUID id, @RequestBody LimitRequest body, Authentication admin) {
		return service.setLimit(id, body.monthlyTokens(), admin);
	}

	@ExceptionHandler(OrganisationException.class)
	ResponseEntity<Map<String, String>> refused(OrganisationException ex) {
		return ResponseEntity.status(ex.status()).body(Map.of("code", ex.code()));
	}
}
