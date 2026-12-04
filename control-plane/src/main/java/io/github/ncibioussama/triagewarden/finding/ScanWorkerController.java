package io.github.ncibioussama.triagewarden.finding;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * The addresses the scan worker calls (roadmap B2). Under /internal, which
 * nginx does not forward: a browser cannot reach them. The claim needs the
 * worker key; everything about a job needs that job's token.
 */
@RestController
@RequestMapping("/internal/scan-jobs")
class ScanWorkerController {

	private static final String BEARER = "Bearer ";

	/** Opengrep and Trivy (and room for one more scanner): one report each, 10 MB at most. */
	private static final int MAX_REPORTS = 3;

	private static final int MAX_SARIF_CHARS = 10 * 1024 * 1024;

	private final ScanJobService jobs;

	ScanWorkerController(ScanJobService jobs) {
		this.jobs = jobs;
	}

	@PostMapping("/claim")
	ResponseEntity<ScanJobService.Claim> claim(
			@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
		if (!jobs.isWorker(bearer(authorization))) {
			throw new FindingException(HttpStatus.UNAUTHORIZED, "invalid_token");
		}
		return jobs.claim().map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
	}

	@GetMapping("/{id}/input")
	ResponseEntity<byte[]> input(@PathVariable UUID id,
			@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
		return ResponseEntity.ok()
			.contentType(MediaType.APPLICATION_OCTET_STREAM)
			.body(jobs.input(id, bearer(authorization)));
	}

	record HeartbeatAnswer(boolean keepGoing) {
	}

	@PostMapping("/{id}/heartbeat")
	HeartbeatAnswer heartbeat(@PathVariable UUID id,
			@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
		return new HeartbeatAnswer(jobs.heartbeat(id, bearer(authorization)));
	}

	record ReportBody(@NotBlank @Size(max = 40) String tool, @NotNull @Size(max = MAX_SARIF_CHARS) String sarif) {
	}

	record ResultBody(@NotNull @Size(max = MAX_REPORTS) List<@Valid ReportBody> reports) {
	}

	record ResultAnswer(int findings) {
	}

	@PostMapping("/{id}/result")
	ResultAnswer result(@PathVariable UUID id,
			@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
			@Valid @RequestBody ResultBody body) {
		List<ScanJobService.Report> reports = body.reports()
			.stream()
			.map((report) -> new ScanJobService.Report(report.tool(), report.sarif()))
			.toList();
		return new ResultAnswer(jobs.complete(id, bearer(authorization), reports));
	}

	record FailureBody(@NotBlank @Size(max = 40) String reason) {
	}

	@PostMapping("/{id}/failed")
	ResponseEntity<Void> failed(@PathVariable UUID id,
			@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
			@Valid @RequestBody FailureBody body) {
		jobs.fail(id, bearer(authorization), body.reason());
		return ResponseEntity.noContent().build();
	}

	@ExceptionHandler(FindingException.class)
	ResponseEntity<Map<String, String>> refused(FindingException ex) {
		return ResponseEntity.status(ex.status()).body(Map.of("code", ex.code()));
	}

	private static String bearer(String authorization) {
		return authorization != null && authorization.startsWith(BEARER) ? authorization.substring(BEARER.length())
				: null;
	}
}
