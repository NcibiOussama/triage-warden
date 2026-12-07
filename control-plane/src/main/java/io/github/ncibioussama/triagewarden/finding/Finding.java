package io.github.ncibioussama.triagewarden.finding;

import java.util.UUID;

import io.github.ncibioussama.triagewarden.organisation.EncryptedText;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "finding")
class Finding {

	@Id
	private UUID id;

	@Column(name = "scan_id")
	private UUID scanId;

	@Column(name = "rule_id")
	private String ruleId;

	private String message;

	@Enumerated(EnumType.STRING)
	private Severity severity;

	@Column(name = "severity_rank")
	private int severityRank;

	@Column(name = "file_path")
	private String filePath;

	@Column(name = "start_line")
	private Integer startLine;

	@Column(name = "end_line")
	private Integer endLine;

	/** Code from the report: encrypted in the database with the organisation's key. */
	@Convert(converter = EncryptedText.class)
	private String snippet;

	/** The same weakness in every scan of the project (roadmap B5); null before B5. */
	@Column(name = "tracked_id")
	private UUID trackedId;

	/** Whether the weakness was already known in the project before this scan. */
	@Column(name = "seen_before")
	private boolean seenBefore;

	protected Finding() {
	}

	Finding(UUID id, UUID scanId, SarifParser.ParsedFinding parsed) {
		this.id = id;
		this.scanId = scanId;
		this.ruleId = parsed.ruleId();
		this.message = parsed.message();
		this.severity = parsed.severity();
		this.severityRank = parsed.severity().ordinal();
		this.filePath = parsed.filePath();
		this.startLine = parsed.startLine();
		this.endLine = parsed.endLine();
		this.snippet = parsed.snippet();
	}

	UUID getId() {
		return id;
	}

	UUID getScanId() {
		return scanId;
	}

	String getRuleId() {
		return ruleId;
	}

	String getMessage() {
		return message;
	}

	Severity getSeverity() {
		return severity;
	}

	String getFilePath() {
		return filePath;
	}

	Integer getStartLine() {
		return startLine;
	}

	Integer getEndLine() {
		return endLine;
	}

	String getSnippet() {
		return snippet;
	}

	void track(UUID trackedId, boolean seenBefore) {
		this.trackedId = trackedId;
		this.seenBefore = seenBefore;
	}

	UUID getTrackedId() {
		return trackedId;
	}

	boolean isSeenBefore() {
		return seenBefore;
	}
}
