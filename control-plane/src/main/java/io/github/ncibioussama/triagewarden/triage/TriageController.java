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

	private final ReviewService reviews;

	private final BatchTriageService batches;

	TriageController(TriageService service, ReviewService reviews, BatchTriageService batches) {
		this.service = service;
		this.reviews = reviews;
		this.batches = batches;
	}

	/** Triages every finding of the report that has no verdict yet, in the background (roadmap B6). */
	@PostMapping("/api/scans/{scanId}/triage-all")
	ResponseEntity<BatchTriageService.BatchView> triageAll(@PathVariable UUID scanId,
			@RequestBody(required = false) TriageOptions options) {
		return ResponseEntity.accepted().body(batches.start(scanId, options == null ? null : options.language()));
	}

	@PostMapping("/api/scans/{scanId}/triage-all/stop")
	BatchTriageService.BatchView stopTriageAll(@PathVariable UUID scanId) {
		return batches.stop(scanId);
	}

	/** The newest report triage of the report; 204 when there was none. */
	@GetMapping("/api/scans/{scanId}/triage-all")
	ResponseEntity<BatchTriageService.BatchView> triageAllState(@PathVariable UUID scanId) {
		return batches.latest(scanId).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
	}

	/** correctVerdict: TRUE_POSITIVE (a real vulnerability) or FALSE_POSITIVE (not one). */
	record ReviewRequest(Verdict correctVerdict) {
	}

	@PostMapping("/api/findings/{id}/review")
	ReviewService.Review review(@PathVariable UUID id, @RequestBody ReviewRequest body) {
		return reviews.review(id, body.correctVerdict());
	}

	/** How often each model was right on the reviewed findings of the organisation. */
	@GetMapping("/api/reviews/accuracy")
	List<ReviewService.ModelAccuracy> accuracy() {
		return reviews.accuracy();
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
		List<TriageView> verdicts = service.ofScan(scanId);
		Map<UUID, ReviewService.Review> current = reviews.currentReviews(verdicts);
		return verdicts.stream().map((verdict) -> verdict.withReview(current.get(verdict.findingId()))).toList();
	}

	@ExceptionHandler(TriageException.class)
	ResponseEntity<Map<String, String>> failed(TriageException ex) {
		return ResponseEntity.status(ex.status()).body(Map.of("code", ex.code()));
	}
}
