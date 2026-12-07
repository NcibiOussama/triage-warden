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

	/**
	 * The finding the model really looked at: this one, or the same weakness
	 * in an earlier scan when the verdict was carried over (roadmap B5).
	 * Reviews are kept against it. Null means this finding.
	 */
	@Column(name = "origin_finding_id")
	private UUID originFindingId;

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
		this.originFindingId = findingId;
	}

	/** The same verdict for the same weakness found again in a later scan. */
	TriageResult carriedTo(UUID laterFindingId, UUID laterScanId) {
		TriageResult copy = new TriageResult(laterFindingId, laterScanId);
		copy.originFindingId = origin();
		copy.verdict = verdict;
		copy.confidence = confidence;
		copy.reason = reason;
		copy.providerName = providerName;
		copy.model = model;
		copy.contextKind = contextKind;
		copy.contextLines = contextLines;
		copy.createdAt = createdAt;
		copy.modelLevel = modelLevel;
		return copy;
	}

	UUID getFindingId() {
		return findingId;
	}

	void record(Verdict verdict, int confidence, String reason, String providerName, String model, String contextKind,
			int contextLines, Instant at, String modelLevel) {
		// A new triage of this finding: no longer the verdict of an earlier scan.
		this.originFindingId = findingId;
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
				createdAt, modelLevel, null, origin(), !origin().equals(findingId));
	}

	private UUID origin() {
		return originFindingId == null ? findingId : originFindingId;
	}

	/**
	 * @param review the newest review of this verdict, or null when nobody reviewed it yet
	 * @param originFindingId the finding the model looked at
	 * @param carriedOver true when the verdict comes from an earlier scan of the project
	 */
	record TriageView(UUID findingId, Verdict verdict, int confidence, String reason, String providerName, String model,
			String contextKind, int contextLines, Instant createdAt, String modelLevel, ReviewService.Review review,
			UUID originFindingId, boolean carriedOver) {

		TriageView withReview(ReviewService.Review review) {
			return new TriageView(findingId, verdict, confidence, reason, providerName, model, contextKind,
					contextLines, createdAt, modelLevel, review, originFindingId, carriedOver);
		}
	}
}
