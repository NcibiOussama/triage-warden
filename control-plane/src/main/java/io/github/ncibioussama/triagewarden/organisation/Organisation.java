package io.github.ncibioussama.triagewarden.organisation;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "organisation")
class Organisation {

	@Id
	private UUID id;

	private String name;

	@Column(name = "created_at")
	private Instant createdAt;

	/** Set by a platform admin; null while the organisation is active. */
	@Column(name = "suspended_at")
	private Instant suspendedAt;

	/** The platform's own organisation (benchmark); never a client. */
	private boolean platform;

	/** Set by a platform admin; null: the default limit of the configuration. */
	@Column(name = "monthly_token_limit")
	private Long monthlyTokenLimit;

	protected Organisation() {
	}

	Organisation(UUID id, String name, Instant createdAt) {
		this.id = id;
		this.name = name;
		this.createdAt = createdAt;
	}

	UUID getId() {
		return id;
	}

	String getName() {
		return name;
	}

	void setName(String name) {
		this.name = name;
	}

	Instant getCreatedAt() {
		return createdAt;
	}

	boolean isSuspended() {
		return suspendedAt != null;
	}

	void suspend(Instant at) {
		this.suspendedAt = at;
	}

	void resume() {
		this.suspendedAt = null;
	}

	boolean isPlatform() {
		return platform;
	}

	void markAsPlatform() {
		this.platform = true;
	}

	Long getMonthlyTokenLimit() {
		return monthlyTokenLimit;
	}

	void setMonthlyTokenLimit(Long limit) {
		this.monthlyTokenLimit = limit;
	}
}
