package io.github.ncibioussama.triagewarden.finding;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "scan")
class Scan {

	@Id
	private UUID id;

	private String name;

	private String tool;

	@Column(name = "imported_at")
	private Instant importedAt;

	@Column(name = "project_id")
	private UUID projectId;

	@Column(name = "critical_count")
	private int criticalCount;

	@Column(name = "high_count")
	private int highCount;

	@Column(name = "medium_count")
	private int mediumCount;

	@Column(name = "low_count")
	private int lowCount;

	@Column(name = "source_files")
	private int sourceFiles;

	/** Compared with the previous finished scan of the project; null without one (roadmap B5). */
	@Column(name = "new_count")
	private Integer newCount;

	@Column(name = "gone_count")
	private Integer goneCount;

	/** What the scan looked for (roadmap B7): "owasp-top10-2025" or "owasp-top10-2025/A05"; null: everything. */
	private String theme;

	/** How many files the findings point to; not stored. */
	@jakarta.persistence.Transient
	private int wanted;

	protected Scan() {
	}

	Scan(UUID id, UUID projectId, String name, String tool, Instant importedAt) {
		this.id = id;
		this.projectId = projectId;
		this.name = name;
		this.tool = tool;
		this.importedAt = importedAt;
	}

	UUID getProjectId() {
		return projectId;
	}

	void count(Severity severity) {
		switch (severity) {
			case CRITICAL -> criticalCount++;
			case HIGH -> highCount++;
			case MEDIUM -> mediumCount++;
			case LOW -> lowCount++;
		}
	}

	void compared(Integer newCount, Integer goneCount) {
		this.newCount = newCount;
		this.goneCount = goneCount;
	}

	Integer getNewCount() {
		return newCount;
	}

	Integer getGoneCount() {
		return goneCount;
	}

	String getTheme() {
		return theme;
	}

	void lookFor(String theme) {
		this.theme = theme;
	}

	void setSourceFiles(int sourceFiles) {
		this.sourceFiles = sourceFiles;
	}

	void setWanted(int wanted) {
		this.wanted = wanted;
	}

	int getWanted() {
		return wanted;
	}

	int getSourceFiles() {
		return sourceFiles;
	}

	UUID getId() {
		return id;
	}

	String getName() {
		return name;
	}

	String getTool() {
		return tool;
	}

	Instant getImportedAt() {
		return importedAt;
	}

	int getCriticalCount() {
		return criticalCount;
	}

	int getHighCount() {
		return highCount;
	}

	int getMediumCount() {
		return mediumCount;
	}

	int getLowCount() {
		return lowCount;
	}
}
