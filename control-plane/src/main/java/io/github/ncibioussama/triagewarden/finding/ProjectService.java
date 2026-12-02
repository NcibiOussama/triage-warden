package io.github.ncibioussama.triagewarden.finding;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.ncibioussama.triagewarden.organisation.AuditLog;

/**
 * The projects of the current organisation (row-level security keeps every
 * query inside it). Deleting a project deletes its reports.
 */
@Service
class ProjectService {

	static final String DEFAULT_NAME = "Default project";

	private static final int NAME_MAX = 80;

	private static final int DESCRIPTION_MAX = 500;

	private final ProjectRepository projects;

	private final JdbcTemplate jdbc;

	private final AuditLog audit;

	ProjectService(ProjectRepository projects, JdbcTemplate jdbc, AuditLog audit) {
		this.projects = projects;
		this.jdbc = jdbc;
		this.audit = audit;
	}

	/** A project with what it holds: numbers only. */
	record ProjectView(UUID id, String name, String description, Instant createdAt, long reports, long findings,
			Instant lastImport) {
	}

	@Transactional(readOnly = true)
	List<ProjectView> list() {
		Map<UUID, long[]> counts = new HashMap<>();
		Map<UUID, Instant> last = new HashMap<>();
		jdbc.query("""
				select s.project_id, count(distinct s.id) as reports, count(f.id) as findings,
				       max(s.imported_at) as last_import
				from scan s left join finding f on f.scan_id = s.id
				group by s.project_id""", (row) -> {
			UUID id = row.getObject("project_id", UUID.class);
			counts.put(id, new long[] { row.getLong("reports"), row.getLong("findings") });
			Timestamp at = row.getTimestamp("last_import");
			if (at != null) {
				last.put(id, at.toInstant());
			}
		});
		return projects.findAllByOrderByNameAsc()
			.stream()
			.map((project) -> {
				long[] count = counts.getOrDefault(project.getId(), new long[2]);
				return new ProjectView(project.getId(), project.getName(), project.getDescription(),
						project.getCreatedAt(), count[0], count[1], last.get(project.getId()));
			})
			.toList();
	}

	@Transactional
	ProjectView create(String name, String description) {
		String cleanName = cleanName(name);
		requireFreeName(cleanName, null);
		Project project = projects.save(
				new Project(UUID.randomUUID(), cleanName, cleanDescription(description), Instant.now()));
		audit.record("project.created", cleanName, Map.of());
		return new ProjectView(project.getId(), project.getName(), project.getDescription(), project.getCreatedAt(),
				0, 0, null);
	}

	@Transactional
	ProjectView rename(UUID id, String name, String description) {
		Project project = require(id);
		String cleanName = cleanName(name);
		requireFreeName(cleanName, id);
		String before = project.getName();
		project.rename(cleanName, cleanDescription(description));
		audit.record("project.renamed", cleanName, Map.of("from", before));
		return list().stream().filter((view) -> view.id().equals(id)).findFirst().orElseThrow();
	}

	@Transactional
	void delete(UUID id) {
		Project project = require(id);
		// The database deletes the reports of the project with it (on delete cascade).
		projects.delete(project);
		audit.record("project.deleted", project.getName(), Map.of());
	}

	/** The project a report goes to: the given one, or the first one, made if there is none. */
	@Transactional
	UUID forImport(UUID wanted) {
		if (wanted != null) {
			return require(wanted).getId();
		}
		return projects.findFirstByOrderByCreatedAtAsc()
			.orElseGet(() -> projects.save(new Project(UUID.randomUUID(), DEFAULT_NAME, null, Instant.now())))
			.getId();
	}

	private Project require(UUID id) {
		return projects.findById(id)
			.orElseThrow(() -> new FindingException(HttpStatus.NOT_FOUND, "project_not_found"));
	}

	private void requireFreeName(String name, UUID ownId) {
		projects.findByNameIgnoreCase(name)
			.filter((other) -> !other.getId().equals(ownId))
			.ifPresent((other) -> {
				throw new FindingException(HttpStatus.CONFLICT, "project_name_taken");
			});
	}

	private static String cleanName(String name) {
		String clean = name == null ? "" : name.strip();
		if (clean.isEmpty()) {
			throw FindingException.invalid("project_name_required");
		}
		if (clean.length() > NAME_MAX || clean.chars().anyMatch(Character::isISOControl)) {
			throw FindingException.invalid("project_name_invalid");
		}
		return clean;
	}

	private static String cleanDescription(String description) {
		String clean = description == null ? "" : description.strip();
		if (clean.length() > DESCRIPTION_MAX) {
			throw FindingException.invalid("project_description_invalid");
		}
		return clean.isEmpty() ? null : clean;
	}
}
