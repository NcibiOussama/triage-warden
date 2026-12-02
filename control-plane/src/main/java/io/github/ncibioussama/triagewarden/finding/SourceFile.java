package io.github.ncibioussama.triagewarden.finding;

import java.util.UUID;

import io.github.ncibioussama.triagewarden.organisation.EncryptedText;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The content of one source file that findings of a scan point to. */
@Entity
@Table(name = "source_file")
class SourceFile {

	@Id
	private UUID id;

	@Column(name = "scan_id")
	private UUID scanId;

	private String path;

	/** Encrypted in the database with the organisation's key. */
	@Convert(converter = EncryptedText.class)
	private String content;

	protected SourceFile() {
	}

	SourceFile(UUID id, UUID scanId, String path, String content) {
		this.id = id;
		this.scanId = scanId;
		this.path = path;
		this.content = content;
	}

	String getPath() {
		return path;
	}

	String getContent() {
		return content;
	}
}
