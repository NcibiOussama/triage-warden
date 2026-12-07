package io.github.ncibioussama.triagewarden.finding;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A scan that the platform runs on a client's code (roadmap B2). A platform
 * table: ids, status and times only, never client content. Always read it
 * filtered by organisation, except for the worker's claim.
 */
@Entity
@Table(name = "scan_job")
class ScanJob {

	enum Status {

		QUEUED, RUNNING, DONE, FAILED, TIMED_OUT, CANCELLED;

		boolean finished() {
			return this != QUEUED && this != RUNNING;
		}
	}

	@Id
	private UUID id;

	@Column(name = "organisation_id")
	private UUID organisationId;

	@Column(name = "scan_id")
	private UUID scanId;

	@Enumerated(EnumType.STRING)
	private Status status;

	private String error;

	@Column(name = "token_hash")
	private String tokenHash;

	@Column(name = "created_at")
	private Instant createdAt;

	@Column(name = "started_at")
	private Instant startedAt;

	@Column(name = "heartbeat_at")
	private Instant heartbeatAt;

	@Column(name = "finished_at")
	private Instant finishedAt;

	protected ScanJob() {
	}

	ScanJob(UUID id, UUID organisationId, UUID scanId, Instant createdAt) {
		this.id = id;
		this.organisationId = organisationId;
		this.scanId = scanId;
		this.status = Status.QUEUED;
		this.createdAt = createdAt;
	}

	void heartbeat(Instant at) {
		this.heartbeatAt = at;
	}

	void finish(Status end, String error, Instant at) {
		this.status = end;
		this.error = error;
		this.finishedAt = at;
	}

	UUID getId() {
		return id;
	}

	UUID getOrganisationId() {
		return organisationId;
	}

	UUID getScanId() {
		return scanId;
	}

	Status getStatus() {
		return status;
	}

	String getError() {
		return error;
	}

	String getTokenHash() {
		return tokenHash;
	}

	Instant getCreatedAt() {
		return createdAt;
	}

	Instant getStartedAt() {
		return startedAt;
	}

	Instant getHeartbeatAt() {
		return heartbeatAt;
	}

	Instant getFinishedAt() {
		return finishedAt;
	}
}
