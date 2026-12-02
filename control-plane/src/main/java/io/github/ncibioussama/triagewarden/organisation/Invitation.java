package io.github.ncibioussama.triagewarden.organisation;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** An invitation to join an organisation. Only the hash of its secret is kept. */
@Entity
@Table(name = "invitation")
class Invitation {

	@Id
	private UUID id;

	@ManyToOne(fetch = FetchType.EAGER, optional = false)
	@JoinColumn(name = "organisation_id")
	private Organisation organisation;

	private String email;

	@Enumerated(EnumType.STRING)
	private Role role;

	@Column(name = "token_hash")
	private String tokenHash;

	@Column(name = "created_at")
	private Instant createdAt;

	@Column(name = "expires_at")
	private Instant expiresAt;

	@Column(name = "accepted_at")
	private Instant acceptedAt;

	protected Invitation() {
	}

	Invitation(UUID id, Organisation organisation, String email, Role role, String tokenHash, Instant createdAt,
			Instant expiresAt) {
		this.id = id;
		this.organisation = organisation;
		this.email = email;
		this.role = role;
		this.tokenHash = tokenHash;
		this.createdAt = createdAt;
		this.expiresAt = expiresAt;
	}

	UUID getId() {
		return id;
	}

	Organisation getOrganisation() {
		return organisation;
	}

	String getEmail() {
		return email;
	}

	Role getRole() {
		return role;
	}

	Instant getCreatedAt() {
		return createdAt;
	}

	Instant getExpiresAt() {
		return expiresAt;
	}

	/** Not used yet and not expired. */
	boolean isOpen(Instant now) {
		return acceptedAt == null && now.isBefore(expiresAt);
	}

	void accept(Instant now) {
		this.acceptedAt = now;
	}
}
