package io.github.ncibioussama.triagewarden.finding;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

/**
 * A code finding and a DAST alert on the same method and weakness (roadmap
 * B8c). The organisation is set by the database from the session.
 */
@Entity
@Table(name = "finding_link")
@IdClass(FindingLink.Key.class)
class FindingLink {

	@Id
	@Column(name = "code_finding_id")
	private UUID codeFindingId;

	@Id
	@Column(name = "web_finding_id")
	private UUID webFindingId;

	@Column(name = "linked_at")
	private Instant linkedAt;

	protected FindingLink() {
	}

	FindingLink(UUID codeFindingId, UUID webFindingId, Instant linkedAt) {
		this.codeFindingId = codeFindingId;
		this.webFindingId = webFindingId;
		this.linkedAt = linkedAt;
	}

	UUID getCodeFindingId() {
		return codeFindingId;
	}

	UUID getWebFindingId() {
		return webFindingId;
	}

	/** The other finding of the link, seen from one of them. */
	UUID other(UUID findingId) {
		return findingId.equals(codeFindingId) ? webFindingId : codeFindingId;
	}

	record Key(UUID codeFindingId, UUID webFindingId) implements Serializable {

		Key() {
			this(null, null);
		}
	}
}
