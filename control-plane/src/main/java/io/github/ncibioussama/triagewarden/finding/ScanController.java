package io.github.ncibioussama.triagewarden.finding;

import java.io.IOException;
import java.io.InputStream;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/scans")
class ScanController {

	private static final long MAX_REPORT_BYTES = 10L * 1024 * 1024;

	private final ScanService service;

	private final ScanJobService jobs;

	ScanController(ScanService service, ScanJobService jobs) {
		this.service = service;
		this.jobs = jobs;
	}

	/**
	 * Source code to scan (roadmap B2): the platform runs the scanners on it.
	 * The report appears at once as "Queued"; its findings come when the scan
	 * worker is done.
	 */
	@PostMapping("/code")
	@ResponseStatus(HttpStatus.ACCEPTED)
	ScanView scanCode(@RequestParam("source") MultipartFile source,
			@RequestParam(name = "project", required = false) UUID project,
			@RequestParam(name = "theme", required = false) String theme) throws IOException {
		if (source.isEmpty()) {
			throw FindingException.invalid("not_a_zip");
		}
		return jobs.enqueue(project, ScanService.cleanName(source.getOriginalFilename(), true), source.getBytes(),
				theme);
	}

	/** Stops a scan that is queued or running. */
	@PostMapping("/{id}/cancel")
	ScanView cancel(@PathVariable UUID id) {
		return jobs.cancel(id);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	ScanView upload(@RequestParam("file") MultipartFile file,
			@RequestParam(name = "source", required = false) MultipartFile source,
			@RequestParam(name = "project", required = false) UUID project,
			@RequestParam(name = "theme", required = false) String theme) throws IOException {
		if (file.isEmpty()) {
			throw FindingException.invalid("not_sarif");
		}
		// The request may be large because of the source archive, but the
		// report itself keeps its own, smaller limit.
		if (file.getSize() > MAX_REPORT_BYTES) {
			throw new FindingException(HttpStatus.CONTENT_TOO_LARGE, "file_too_large");
		}
		boolean withSource = source != null && !source.isEmpty();
		try (InputStream content = file.getInputStream();
				InputStream sourceZip = withSource ? source.getInputStream() : null) {
			return service.importSarif(project, file.getOriginalFilename(), content, sourceZip, theme);
		}
	}

	/** All reports, or those of one project. */
	@GetMapping
	List<ScanView> list(@RequestParam(name = "project", required = false) UUID project) {
		return service.list(project);
	}

	@GetMapping("/{id}/findings")
	FindingPage findings(@PathVariable UUID id, @RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "50") int size, @RequestParam(required = false) String item) {
		return service.findings(id, page, size, item);
	}

	/** The items of the report's theme list, with their counts (roadmap B7). */
	@GetMapping("/{id}/themes")
	ThemeSummary themes(@PathVariable UUID id) {
		return service.themeSummary(id);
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

	/** A file over the size limit is refused before the controller runs. */
	@RestControllerAdvice
	static class UploadLimit {

		@ExceptionHandler(MaxUploadSizeExceededException.class)
		ResponseEntity<Map<String, String>> tooLarge() {
			return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(Map.of("code", "file_too_large"));
		}
	}
}
