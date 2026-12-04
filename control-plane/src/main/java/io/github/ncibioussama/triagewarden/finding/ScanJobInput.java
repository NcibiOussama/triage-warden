package io.github.ncibioussama.triagewarden.finding;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * The code a scan job works on: a zip, encrypted with the organisation's key.
 * Row-level security applies; the database fills in the organisation.
 */
@Entity
@Table(name = "scan_job_input")
class ScanJobInput {

	@Id
	@Column(name = "job_id")
	private UUID jobId;

	private byte[] content;

	protected ScanJobInput() {
	}

	ScanJobInput(UUID jobId, byte[] content) {
		this.jobId = jobId;
		this.content = content;
	}

	byte[] getContent() {
		return content;
	}
}
