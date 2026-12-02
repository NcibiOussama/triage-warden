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
}
