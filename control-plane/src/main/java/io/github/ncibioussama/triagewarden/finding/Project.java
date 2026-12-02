package io.github.ncibioussama.triagewarden.finding;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One code base of an organisation, and its reports over time. */
@Entity
@Table(name = "project")
class Project {

	@Id
	private UUID id;

	private String name;

	private String description;

	@Column(name = "created_at")
	private Instant createdAt;

	protected Project() {
	}

	Project(UUID id, String name, String description, Instant createdAt) {
		this.id = id;
		this.name = name;
		this.description = description;
		this.createdAt = createdAt;
	}

	UUID getId() {
		return id;
	}

	String getName() {
		return name;
	}

	String getDescription() {
		return description;
	}

	Instant getCreatedAt() {
		return createdAt;
	}

	void rename(String name, String description) {
		this.name = name;
		this.description = description;
	}
}
