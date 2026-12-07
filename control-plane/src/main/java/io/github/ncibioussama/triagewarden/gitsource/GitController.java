package io.github.ncibioussama.triagewarden.gitsource;

import java.net.URI;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GitController {

	private final GitConnectionService service;

	GitController(GitConnectionService service) {
		this.service = service;
	}

	@GetMapping("/api/git/connections")
	GitConnectionService.Overview overview() {
		return service.overview();
	}

	@GetMapping("/api/git/repositories")
	List<GitConnectionService.RepositoryView> repositories() {
		return service.repositories();
	}

	/** The address of GitHub's install page, for the console to open. */
	@PostMapping("/api/git/github/install")
	Map<String, String> install() {
		return Map.of("url", service.startInstall());
	}

	/**
	 * GitHub's "Setup URL": the browser comes back here after the App was
	 * installed. Always answers with a redirect to the Organisation page.
	 */
	@GetMapping("/api/git/github/callback")
	ResponseEntity<Void> callback(@RequestParam(name = "installation_id", required = false) Long installationId,
			@RequestParam(name = "setup_action", required = false) String setupAction,
			@RequestParam(required = false) String code, @RequestParam(required = false) String state) {
		String result;
		if ("update".equals(setupAction) && code == null) {
			// The client changed the repositories on GitHub: nothing to save, the list is read live.
			result = "updated";
		}
		else if ("request".equals(setupAction)) {
			// A member of a GitHub organisation asked its owners to approve the install.
			result = "requested";
		}
		else if (installationId == null) {
			result = "install_state_invalid";
		}
		else {
			try {
				service.finishInstall(installationId, code, state);
				result = "connected";
			}
			catch (GitException ex) {
				result = ex.code();
			}
		}
		return ResponseEntity.status(HttpStatus.FOUND).location(URI.create("/organisation?git=" + result)).build();
	}

	/** @param token never logged, never sent back; stored encrypted */
	record GitLabRequest(String baseUrl, String token) {
	}

	/** Connects a GitLab account with a read-only access token (roadmap B4b). */
	@PostMapping("/api/git/gitlab")
	@ResponseStatus(HttpStatus.CREATED)
	GitConnectionService.ConnectionView connectGitLab(@RequestBody GitLabRequest request) {
		return service.connectGitLab(request.baseUrl(), request.token());
	}

	@DeleteMapping("/api/git/connections/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void disconnect(@PathVariable UUID id) {
		service.disconnect(id);
	}

	/** @param ref a branch, tag or commit; empty for the default branch */
	/** @param theme what to look for (roadmap B7), such as "owasp-top10-2025/A05"; empty: everything */
	record ScanRequest(UUID connectionId, String repository, String ref, UUID project, String theme) {
	}

	/** Downloads the repository and queues its scan; answers with the id of the new report. */
	@PostMapping("/api/scans/git")
	@ResponseStatus(HttpStatus.ACCEPTED)
	Map<String, UUID> scan(@RequestBody ScanRequest request) {
		if (request.connectionId() == null) {
			throw new GitException(HttpStatus.BAD_REQUEST, "connection_not_found");
		}
		return Map.of("id", service.scan(request.connectionId(), request.repository(), request.ref(),
				request.project(), request.theme()));
	}

	@ExceptionHandler(GitException.class)
	ResponseEntity<Map<String, String>> refused(GitException ex) {
		return ResponseEntity.status(ex.status()).body(Map.of("code", ex.code()));
	}
}
