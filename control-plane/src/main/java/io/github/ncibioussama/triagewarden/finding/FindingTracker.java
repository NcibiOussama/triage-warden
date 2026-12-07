package io.github.ncibioussama.triagewarden.finding;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import io.github.ncibioussama.triagewarden.organisation.OrganisationCipher;
import io.github.ncibioussama.triagewarden.organisation.OrganisationContext;

/**
 * Recognises the same weakness from one scan of a project to the next
 * (roadmap B5).
 *
 * A finding is identified by its rule, its file and the code it flags, not by
 * its line number: adding lines above it must not make it a new finding. When
 * the same code is flagged twice by the same rule in a file, the first, second
 * (and so on) occurrence are told apart by their order.
 *
 * <pre>
 * rule + file + flagged code + occurrence ──HMAC (organisation key)──► fingerprint
 * fingerprint already in the project?  yes ─► "seen before", verdict carried over
 *                                      no  ─► a new tracked finding
 * </pre>
 */
@Component
class FindingTracker {

	/** The code of a finding longer than this is cut: a match on its start is enough. */
	private static final int MAX_LINES = 10;

	/** Earlier findings looked at for a verdict to carry over. */
	private static final int MAX_EARLIER = 20;

	/** What Semgrep puts in a report instead of the code when nobody is logged in. */
	private static final String NO_SNIPPET = "requires login";

	private final JdbcTemplate jdbc;

	private final OrganisationCipher cipher;

	private final ScanRepository scans;

	private final FindingRepository findings;

	private final ScanJobRepository jobs;

	private final ApplicationEventPublisher events;

	FindingTracker(JdbcTemplate jdbc, OrganisationCipher cipher, ScanRepository scans, FindingRepository findings,
			ScanJobRepository jobs, ApplicationEventPublisher events) {
		this.jdbc = jdbc;
		this.cipher = cipher;
		this.scans = scans;
		this.findings = findings;
		this.jobs = jobs;
		this.events = events;
	}

	/**
	 * Links each new finding of a scan to its tracked finding, and compares
	 * the scan with the previous finished scan of the project. Call before the
	 * scan and its findings are saved.
	 *
	 * @param sources the source files of the scan, by path (may be empty)
	 * @return for each finding already known, its earlier findings, newest first
	 */
	Map<UUID, List<UUID>> track(Scan scan, List<Finding> rows, Map<String, String> sources) {
		Map<Finding, String> fingerprints = fingerprints(rows, sources);
		Map<String, UUID> trackedIds = new HashMap<>();
		Set<String> known = new HashSet<>();
		if (!fingerprints.isEmpty()) {
			Timestamp at = Timestamp.from(scan.getImportedAt());
			// One statement for all findings; a fingerprint already in the project
			// only gets its "last seen" time moved.
			jdbc.query("""
					insert into tracked_finding (id, project_id, fingerprint, first_seen_at, last_seen_at)
					select gen_random_uuid(), ?, fingerprint, ?, ?
					from unnest(?::varchar[]) as fingerprint
					on conflict (project_id, fingerprint)
					do update set last_seen_at = greatest(tracked_finding.last_seen_at, excluded.last_seen_at)
					returning id, fingerprint, (xmax = 0) as inserted""", (row) -> {
				String fingerprint = row.getString("fingerprint");
				trackedIds.put(fingerprint, row.getObject("id", UUID.class));
				if (!row.getBoolean("inserted")) {
					known.add(fingerprint);
				}
			}, scan.getProjectId(), at, at, (Object) fingerprints.values().toArray(String[]::new));
		}

		Map<UUID, UUID> findingByTracked = new HashMap<>();
		for (Map.Entry<Finding, String> entry : fingerprints.entrySet()) {
			Finding finding = entry.getKey();
			UUID trackedId = trackedIds.get(entry.getValue());
			boolean seenBefore = known.contains(entry.getValue());
			finding.track(trackedId, seenBefore);
			if (seenBefore) {
				findingByTracked.put(trackedId, finding.getId());
			}
		}
		compare(scan, rows);
		return earlier(scan.getId(), findingByTracked);
	}

	/** Tells the other modules (triage) which findings were already known, to carry their verdicts over. */
	void announce(UUID scanId, Map<UUID, List<UUID>> earlier) {
		if (!earlier.isEmpty()) {
			events.publishEvent(new Findings.KnownFindingsFound(scanId, earlier));
		}
	}

	private Map<Finding, String> fingerprints(List<Finding> rows, Map<String, String> sources) {
		// A stable order, so "the second occurrence" means the same one in every scan.
		List<Finding> ordered = new ArrayList<>(rows);
		ordered.sort(Comparator.comparing((Finding f) -> f.getFilePath() == null ? "" : f.getFilePath())
			.thenComparing((Finding f) -> f.getStartLine() == null ? 0 : f.getStartLine())
			.thenComparing(Finding::getRuleId)
			.thenComparing(FindingTracker::webKey));
		Map<String, String[]> lines = new HashMap<>();
		Map<String, Integer> occurrences = new HashMap<>();
		Map<Finding, String> result = new IdentityHashMap<>();
		for (Finding finding : ordered) {
			String key = finding.getRuleId() + "\u0000" + (finding.getFilePath() == null ? "" : finding.getFilePath())
					+ "\u0000" + code(finding, sources, lines);
			int occurrence = occurrences.merge(key, 1, Integer::sum);
			result.put(finding, cipher.fingerprint(key + "\u0000" + occurrence));
		}
		return result;
	}

	/**
	 * The code a finding flags, with spaces evened out (a re-indented line is
	 * the same line). From the uploaded source when there is one, else from the
	 * report's snippet, else only the line number.
	 */
	static String code(Finding finding, Map<String, String> sources, Map<String, String[]> cache) {
		if (finding.getWeb() != null) {
			return webKey(finding);
		}
		String content = finding.getFilePath() == null ? null : sources.get(finding.getFilePath());
		Integer start = finding.getStartLine();
		if (content != null && start != null && start >= 1) {
			String[] lines = cache.computeIfAbsent(finding.getFilePath(), (path) -> content.split("\\R", -1));
			if (start <= lines.length) {
				Integer end = finding.getEndLine();
				int last = Math.min(Math.min(end == null || end < start ? start : end, start + MAX_LINES - 1),
						lines.length);
				return "code:" + normalise(String.join("\n", java.util.Arrays.copyOfRange(lines, start - 1, last)));
			}
		}
		String snippet = finding.getSnippet();
		if (snippet != null && !snippet.isBlank() && !NO_SNIPPET.equalsIgnoreCase(snippet.strip())) {
			return "code:" + normalise(snippet);
		}
		return "line:" + start;
	}

	/**
	 * A DAST alert (roadmap B8) is the same when the method, the path and the
	 * parameter are the same. The host (staging or production), the query
	 * values and the ids in the path ("/users/42") may change between scans;
	 * the attack and the evidence change too.
	 */
	static String webKey(Finding finding) {
		Findings.WebRequest web = finding.getWeb();
		if (web == null) {
			return "";
		}
		return "web:" + (web.method() == null ? "" : web.method()) + " " + path(web.url()) + " "
				+ (web.param() == null ? "" : web.param());
	}

	static String path(String url) {
		if (url == null) {
			return "";
		}
		String path = url;
		int scheme = path.indexOf("://");
		if (scheme >= 0) {
			int slash = path.indexOf('/', scheme + 3);
			path = slash < 0 ? "/" : path.substring(slash);
		}
		int end = path.length();
		for (char stop : new char[] { '?', '#', ';' }) {
			int at = path.indexOf(stop);
			if (at >= 0 && at < end) {
				end = at;
			}
		}
		path = path.substring(0, end);
		String even = java.util.Arrays.stream(path.split("/", -1))
			.map((segment) -> ID_SEGMENT.matcher(segment).matches() ? "{id}" : segment)
			.collect(java.util.stream.Collectors.joining("/"));
		return even.isEmpty() ? "/" : even;
	}

	/** A number, a UUID or a long hexadecimal id. */
	private static final java.util.regex.Pattern ID_SEGMENT = java.util.regex.Pattern
		.compile("\\d+|[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}|[0-9a-fA-F]{16,}");

	static String normalise(String code) {
		StringBuilder out = new StringBuilder();
		for (String line : code.split("\\R")) {
			String even = line.strip().replaceAll("\\s+", " ");
			if (!even.isEmpty()) {
				if (!out.isEmpty()) {
					out.append('\n');
				}
				out.append(even);
			}
		}
		return out.toString();
	}

	/**
	 * New and gone findings, against the previous finished scan of the
	 * project. Not counted when there is none, or when it is from before B5.
	 */
	private void compare(Scan scan, List<Finding> rows) {
		Optional<Scan> previous = previousFinished(scan);
		if (previous.isEmpty()) {
			scan.compared(null, null);
			return;
		}
		Set<UUID> before = new HashSet<>(findings.findTrackedIdsByScanId(previous.get().getId()));
		int previousTotal = previous.get().getCriticalCount() + previous.get().getHighCount()
				+ previous.get().getMediumCount() + previous.get().getLowCount();
		if (before.isEmpty() && previousTotal > 0) {
			scan.compared(null, null);
			return;
		}
		Set<UUID> now = new HashSet<>();
		int newCount = 0;
		for (Finding finding : rows) {
			now.add(finding.getTrackedId());
			if (!finding.isSeenBefore()) {
				newCount++;
			}
		}
		before.removeAll(now);
		scan.compared(newCount, before.size());
	}

	/** The newest other scan of the project, older than this one, whose scanners did not fail. */
	private Optional<Scan> previousFinished(Scan scan) {
		List<Scan> candidates = scans.findAllByProjectIdOrderByImportedAtDesc(scan.getProjectId())
			.stream()
			// A scan for one theme (roadmap B7) is compared with the last scan for the same theme.
			.filter((other) -> !other.getId().equals(scan.getId())
					&& other.getImportedAt().isBefore(scan.getImportedAt())
					&& java.util.Objects.equals(other.getTheme(), scan.getTheme()))
			.toList();
		if (candidates.isEmpty()) {
			return Optional.empty();
		}
		Set<UUID> unfinished = new HashSet<>();
		UUID organisation = OrganisationContext.current().orElseThrow();
		for (ScanJob job : jobs.findByScanIdInAndOrganisationId(candidates.stream().map(Scan::getId).toList(),
				organisation)) {
			if (job.getStatus() != ScanJob.Status.DONE) {
				unfinished.add(job.getScanId());
			}
		}
		return candidates.stream().filter((other) -> !unfinished.contains(other.getId())).findFirst();
	}

	/** For each finding already known, the findings of the same weakness in other scans, newest first. */
	private Map<UUID, List<UUID>> earlier(UUID scanId, Map<UUID, UUID> findingByTracked) {
		Map<UUID, List<UUID>> result = new LinkedHashMap<>();
		if (findingByTracked.isEmpty()) {
			return result;
		}
		jdbc.query("""
				select f.tracked_id, f.id
				from finding f join scan s on s.id = f.scan_id
				where f.tracked_id = any (?::uuid[]) and f.scan_id <> ?
				order by f.tracked_id, s.imported_at desc, f.id""", (row) -> {
			UUID finding = findingByTracked.get(row.getObject("tracked_id", UUID.class));
			List<UUID> list = result.computeIfAbsent(finding, (key) -> new ArrayList<>());
			if (list.size() < MAX_EARLIER) {
				list.add(row.getObject("id", UUID.class));
			}
		}, (Object) findingByTracked.keySet().stream().map(UUID::toString).toArray(String[]::new), scanId);
		return result;
	}
}
