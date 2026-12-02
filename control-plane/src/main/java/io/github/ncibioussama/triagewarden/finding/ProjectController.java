package io.github.ncibioussama.triagewarden.finding;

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

import io.github.ncibioussama.triagewarden.finding.ProjectService.ProjectView;

/**
 * Projects. Reading: every member. Creating: reviewers and up. Renaming and
 * deleting (which deletes the reports): admins and owners. See the rules in
 * identity.SecurityConfig.
 */
@RestController
@RequestMapping("/api/projects")
class ProjectController {

	record ProjectRequest(String name, String description) {
	}

	private final ProjectService service;

	ProjectController(ProjectService service) {
		this.service = service;
	}

	@GetMapping
	List<ProjectView> list() {
		return service.list();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	ProjectView create(@RequestBody ProjectRequest body) {
		return service.create(body.name(), body.description());
	}

	@PutMapping("/{id}")
	ProjectView rename(@PathVariable UUID id, @RequestBody ProjectRequest body) {
		return service.rename(id, body.name(), body.description());
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@PathVariable UUID id) {
		service.delete(id);
	}

	@ExceptionHandler(FindingException.class)
	ResponseEntity<Map<String, String>> refused(FindingException ex) {
		return ResponseEntity.status(ex.status()).body(Map.of("code", ex.code()));
	}
}
