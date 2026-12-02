package io.github.ncibioussama.triagewarden.triage;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "triage_result")
class TriageResult {

	@Id
	@Column(name = "finding_id")
	private UUID findingId;

	@Column(name = "scan_id")
	private UUID scanId;

	@Enumerated(EnumType.STRING)
	private Verdict verdict;

	private int confidence;

	private String reason;

	@Column(name = "provider_name")
	private String providerName;

	private String model;

	@Column(name = "context_kind")
	private String contextKind;

	@Column(name = "context_lines")
	private int contextLines;

	@Column(name = "created_at")
	private Instant createdAt;

	/** The level of the provider at the time: null for the benchmark's own runs. */
	@Column(name = "model_level")
	private String modelLevel;

	protected TriageResult() {
	}

	TriageResult(UUID findingId, UUID scanId) {
		this.findingId = findingId;
		this.scanId = scanId;
	}

	void record(Verdict verdict, int confidence, String reason, String providerName, String model, String contextKind,
			int contextLines, Instant at, String modelLevel) {
		this.modelLevel = modelLevel;
		this.contextKind = contextKind;
		this.contextLines = contextLines;
		this.verdict = verdict;
		this.confidence = confidence;
		this.reason = reason;
		this.providerName = providerName;
		this.model = model;
		this.createdAt = at.truncatedTo(ChronoUnit.MICROS);
	}

	TriageView view() {
		return new TriageView(findingId, verdict, confidence, reason, providerName, model, contextKind, contextLines,
				createdAt, modelLevel, null);
	}

	/** review: the newest review of this verdict, or null when nobody reviewed it yet. */
	record TriageView(UUID findingId, Verdict verdict, int confidence, String reason, String providerName, String model,
			String contextKind, int contextLines, Instant createdAt, String modelLevel, ReviewService.Review review) {

		TriageView withReview(ReviewService.Review review) {
			return new TriageView(findingId, verdict, confidence, reason, providerName, model, contextKind,
					contextLines, createdAt, modelLevel, review);
		}
	}
}
