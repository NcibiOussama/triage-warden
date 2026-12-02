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

/** A user in an organisation, with one role. */
@Entity
@Table(name = "membership")
class Membership {

	@Id
	private UUID id;

	@ManyToOne(fetch = FetchType.EAGER, optional = false)
	@JoinColumn(name = "organisation_id")
	private Organisation organisation;

	@Column(name = "user_subject")
	private String subject;

	private String email;

	@Column(name = "display_name")
	private String displayName;

	@Enumerated(EnumType.STRING)
	private Role role;

	@Column(name = "created_at")
	private Instant createdAt;

	protected Membership() {
	}

	Membership(UUID id, Organisation organisation, String subject, Role role, Instant createdAt) {
		this.id = id;
		this.organisation = organisation;
		this.subject = subject;
		this.role = role;
		this.createdAt = createdAt;
	}

	UUID getId() {
		return id;
	}

	Organisation getOrganisation() {
		return organisation;
	}

	String getSubject() {
		return subject;
	}

	String getEmail() {
		return email;
	}

	String getDisplayName() {
		return displayName;
	}

	/** Copies the name and email of the login, so the member list can show them. */
	void setProfile(String email, String displayName) {
		this.email = email;
		this.displayName = displayName;
	}

	Role getRole() {
		return role;
	}

	void setRole(Role role) {
		this.role = role;
	}

	Instant getCreatedAt() {
		return createdAt;
	}

	CurrentMember toCurrent() {
		return new CurrentMember(id, organisation.getId(), organisation.getName(), role, subject);
	}
}
