package io.github.ncibioussama.triagewarden.settings;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/settings/llm-providers")
class LlmProviderController {

	private final LlmProviderService service;

	LlmProviderController(LlmProviderService service) {
		this.service = service;
	}

	@GetMapping
	List<LlmProviderView> list() {
		return service.list();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	LlmProviderView create(@Valid @RequestBody LlmProviderRequest request) {
		return service.create(request);
	}

	@PutMapping("/{id}")
	LlmProviderView update(@PathVariable UUID id, @Valid @RequestBody LlmProviderRequest request) {
		return service.update(id, request);
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@PathVariable UUID id) {
		service.delete(id);
	}

	/** An admin accepts the risk of a provider below the bar or not measured yet. */
	@PostMapping("/{id}/accept-warning")
	LlmProviderView acceptWarning(@PathVariable UUID id) {
		return service.acceptWarning(id);
	}

	/** Measures the provider again on the platform benchmark, with its own key. */
	@PostMapping("/{id}/qualify")
	LlmProviderView qualify(@PathVariable UUID id) {
		return service.qualifyAgain(id);
	}

	@PostMapping("/{id}/default")
	LlmProviderView makeDefault(@PathVariable UUID id) {
		return service.makeDefault(id);
	}

	@ExceptionHandler(SettingsException.class)
	ResponseEntity<Map<String, String>> refused(SettingsException ex) {
		return ResponseEntity.status(ex.status()).body(Map.of("code", ex.code()));
	}
}
