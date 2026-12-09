package io.github.ncibioussama.triagewarden.finding;

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.ncibioussama.triagewarden.activity.ActivityLog;
import io.github.ncibioussama.triagewarden.activity.ActivityLog.Level;
import io.github.ncibioussama.triagewarden.organisation.AuditLog;

@Service
class ScanService implements Findings {

	private static final int MAX_PAGE_SIZE = 200;

	private static final int MAX_NAME = 200;

	private final ScanRepository scans;

	private final FindingRepository findings;

	private final SarifParser parser;

	private final SourceFileRepository sources;

	private final SourceArchive archive;

	private final ActivityLog activity;

	private final AuditLog audit;

	private ProjectService projects;

	private ScanJobRepository jobs;

	private FindingTracker tracker;

	private ThemeCatalog themes;

	private FindingLinker linker;

	private FindingLinkRepository links;

	@org.springframework.beans.factory.annotation.Autowired
	void setLinks(FindingLinker linker, FindingLinkRepository links) {
		this.linker = linker;
		this.links = links;
	}

	@org.springframework.beans.factory.annotation.Autowired
	void setThemes(ThemeCatalog themes) {
		this.themes = themes;
	}

	@org.springframework.beans.factory.annotation.Autowired
	void setTracker(FindingTracker tracker) {
		this.tracker = tracker;
	}

	@org.springframework.beans.factory.annotation.Autowired
	void setJobs(ScanJobRepository jobs) {
		this.jobs = jobs;
	}

	@org.springframework.beans.factory.annotation.Autowired
	void setProjects(ProjectService projects) {
		this.projects = projects;
	}

	ScanService(ScanRepository scans, FindingRepository findings, SarifParser parser, SourceFileRepository sources,
			SourceArchive archive, ActivityLog activity, AuditLog audit) {
		this.audit = audit;
		this.activity = activity;
		this.scans = scans;
		this.findings = findings;
		this.parser = parser;
		this.sources = sources;
		this.archive = archive;
	}

	@Transactional
	/**
	 * @param sourceZip the source code of the scanned project as a zip, or null
	 */
	ScanView importSarif(String fileName, InputStream content, InputStream sourceZip) {
		return importSarif(null, fileName, content, sourceZip, null);
	}

	/**
	 * @param projectId the project of the report; null: the first project of
	 * the organisation, made if there is none
	 * @param theme what to keep (roadmap B7), as {@link ThemeCatalog#find}
	 * reads it; null or empty: everything
	 */
	@Transactional
	ScanView importSarif(UUID projectId, String fileName, InputStream content, InputStream sourceZip, String theme) {
		String chosen = themeKey(theme);
		UUID project = projects.forImport(projectId);
		SarifParser.ParsedScan parsed = parser.parse(content);
		Scan scan = new Scan(UUID.randomUUID(), project, cleanName(fileName, true), parsed.tool(), Instant.now());
		scan.lookFor(chosen);
		int total = store(scan, List.of(parsed), sourceZip, false);
		// In the same transaction: a refused import leaves no log behind.
		activity.record(scan.getId(), null, Level.INFO, "import.parsed",
				Map.of("file", scan.getName(), "tool", scan.getTool(), "total", total));
		logSource(scan, sourceZip != null);
		logCompared(scan, total);
		audit.record("scan.imported", scan.getName(),
				Map.of("tool", scan.getTool(), "findings", total, "sourceFiles", scan.getSourceFiles()));
		return ScanView.of(scan);
	}

	/**
	 * A report that a scan job will fill (roadmap B2): no findings yet.
	 *
	 * @param projectId the project; null: the first project of the organisation
	 */
	@Transactional
	Scan createPending(UUID projectId, String fileName, String tools, String theme) {
		String chosen = themeKey(theme);
		UUID project = projects.forImport(projectId);
		Scan scan = new Scan(UUID.randomUUID(), project, cleanName(fileName, false), tools, Instant.now());
		scan.lookFor(chosen);
		return scans.save(scan);
	}

	/** The key of a known theme, null for everything; an unknown one is refused. */
	String themeKey(String theme) {
		if (theme == null || theme.isBlank()) {
			return null;
		}
		return themes.find(theme).map(ThemeCatalog.Theme::key).orElseThrow(() -> FindingException.invalid("theme_unknown"));
	}

	/**
	 * Adds the results of a scan job to its report, with the source files the
	 * findings point to. Runs in the organisation of the job.
	 *
	 * @return the number of findings
	 */
	@Transactional
	int fill(UUID scanId, List<SarifParser.ParsedScan> reports, InputStream sourceZip) {
		Scan scan = scans.findById(scanId).orElseThrow(() -> new FindingException(HttpStatus.NOT_FOUND, "not_found"));
		int total = store(scan, reports, sourceZip, true);
		logSource(scan, true);
		logCompared(scan, total);
		return total;
	}

	/** One report with the state of its scan job. */
	@Transactional(readOnly = true)
	ScanView view(UUID scanId, ScanJob job) {
		return ScanView.of(scans.findById(scanId).orElseThrow(() -> new FindingException(HttpStatus.NOT_FOUND,
				"not_found")), job);
	}

	/** Saves the findings of the reports and the source files they point to. */
	/**
	 * @param lenient true: an archive we cannot read gives no source files
	 * instead of refusing (the scanners already read it)
	 */
	private int store(Scan scan, List<SarifParser.ParsedScan> reports, InputStream sourceZip, boolean lenient) {
		List<Finding> rows = new ArrayList<>();
		Set<String> paths = new HashSet<>();
		// Roadmap B7: a scan with a theme keeps only the findings of that theme.
		// Every finding is grouped by the items of the list it belongs to.
		ThemeCatalog.Theme theme = themes.orDefault(scan.getTheme());
		boolean filtered = scan.getTheme() != null;
		int all = 0;
		for (SarifParser.ParsedScan report : reports) {
			for (SarifParser.ParsedFinding parsed : report.findings()) {
				all++;
				List<String> items = theme.itemsOf(ThemeCatalog.classes(parsed.classes()))
					.stream()
					.map(ThemeCatalog.Item::id)
					.toList();
				if (filtered && items.isEmpty()) {
					continue;
				}
				Finding finding = new Finding(UUID.randomUUID(), scan.getId(), parsed);
				finding.setThemeItems(items);
				scan.count(parsed.severity());
				rows.add(finding);
				if (parsed.filePath() != null) {
					paths.add(parsed.filePath());
				}
			}
		}

		List<SourceFile> files = new ArrayList<>();
		Map<String, String> read = Map.of();
		// Roadmap B8b: DAST alerts have a URL and no file. With the source
		// code, the routes it declares say which method handles each URL.
		List<Finding> alerts = rows.stream().filter((row) -> row.getWeb() != null && row.getFilePath() == null).toList();
		RouteIndex routes = sourceZip != null && !alerts.isEmpty() ? new RouteIndex() : null;
		Map<String, Object> routeCounts = null;
		if (sourceZip != null) {
			try {
				read = archive.read(sourceZip, paths, routes);
			}
			catch (FindingException ex) {
				if (!lenient) {
					throw ex;
				}
				read = Map.of();
			}
			if (routes != null) {
				int linked = 0;
				for (Finding alert : alerts) {
					Optional<RouteIndex.Route> handler = routes.match(alert.getWeb().method(), alert.getWeb().url());
					if (handler.isPresent()) {
						alert.handledBy(handler.get().file(), handler.get().startLine(), handler.get().endLine());
						paths.add(handler.get().file());
						linked++;
					}
				}
				routeCounts = Map.<String, Object>of("routes", routes.size(), "linked", linked, "alerts", alerts.size());
			}
			for (Map.Entry<String, String> file : read.entrySet()) {
				// Only the files a finding points to: not every file with routes.
				if (paths.contains(file.getKey())) {
					files.add(new SourceFile(UUID.randomUUID(), scan.getId(), file.getKey(), file.getValue()));
				}
			}
		}
		scan.setSourceFiles(files.size());
		scan.setWanted(paths.size());
		// Roadmap B5: the same weakness as in an earlier scan of the project is recognised.
		// The tracker writes with plain SQL: the project may have just been made
		// in this transaction, so it must reach the database first.
		findings.flush();
		Map<UUID, List<UUID>> earlier = tracker.track(scan, rows, read);
		scans.save(scan);
		findings.saveAll(rows);
		sources.saveAll(files);
		findings.flush();
		tracker.announce(scan.getId(), earlier);
		// Roadmap B8c: the same weakness found by a code scan and by ZAP.
		linker.link(scan, rows)
			.ifPresent((linked) -> activity.record(scan.getId(), null, Level.INFO, "import.linked", linked));
		if (routeCounts != null) {
			activity.record(scan.getId(), null, Level.INFO, "import.routes", routeCounts);
		}
		if (filtered) {
			activity.record(scan.getId(), null, Level.INFO, "scan.theme",
					Map.of("theme", theme.key(), "kept", rows.size(), "total", all));
		}
		return rows.size();
	}

	/** New, already known and gone findings, against the previous scan of the project (roadmap B5). */
	private void logCompared(Scan scan, int total) {
		if (scan.getNewCount() != null) {
			activity.record(scan.getId(), null, Level.INFO, "import.compared", Map.of("new", scan.getNewCount(),
					"known", total - scan.getNewCount(), "gone", scan.getGoneCount()));
		}
	}

	private void logSource(Scan scan, boolean withSource) {
		if (withSource) {
			activity.record(scan.getId(), null, Level.INFO, "import.source",
					Map.of("kept", scan.getSourceFiles(), "wanted", scan.getWanted()));
		}
		else {
			activity.record(scan.getId(), null, Level.INFO, "import.no_source", Map.of());
		}
	}

	@Transactional(readOnly = true)
	List<ScanView> list() {
		return withJobs(scans.findAllByOrderByImportedAtDesc());
	}

	@Transactional(readOnly = true)
	List<ScanView> list(UUID projectId) {
		return projectId == null ? list() : withJobs(scans.findAllByProjectIdOrderByImportedAtDesc(projectId));
	}

	/** The reports, each with the state of its scan job when the platform ran the scanners. */
	private List<ScanView> withJobs(List<Scan> found) {
		if (found.isEmpty()) {
			return List.of();
		}
		UUID organisation = io.github.ncibioussama.triagewarden.organisation.OrganisationContext.current()
			.orElseThrow();
		Map<UUID, ScanJob> byScan = new java.util.HashMap<>();
		for (ScanJob job : jobs.findByScanIdInAndOrganisationId(found.stream().map(Scan::getId).toList(),
				organisation)) {
			byScan.put(job.getScanId(), job);
		}
		return found.stream().map((scan) -> ScanView.of(scan, byScan.get(scan.getId()))).toList();
	}

	@Transactional(readOnly = true)
	FindingPage findings(UUID scanId, int page, int size) {
		return findings(scanId, page, size, null);
	}

	/** @param item only the findings of this item of the report's list (roadmap B7); null: all */
	@Transactional(readOnly = true)
	FindingPage findings(UUID scanId, int page, int size, String item) {
		requireScan(scanId);
		int safePage = Math.max(page, 0);
		int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
		if (item != null && !item.isBlank() && !item.matches("[A-Za-z0-9-]{1,20}")) {
			throw FindingException.invalid("item_unknown");
		}
		Page<Finding> result = item == null || item.isBlank()
				? findings.findPage(scanId, PageRequest.of(safePage, safeSize))
				: findings.findByScanIdAndItem(scanId, "% " + item + " %", PageRequest.of(safePage, safeSize));
		Set<String> withSource = new HashSet<>(sources.findPathsByScanId(scanId));
		Map<UUID, List<FindingView.Linked>> linked = linked(result.getContent());
		return new FindingPage(result.getContent()
			.stream()
			.map((finding) -> FindingView.of(finding, withSource.contains(finding.getFilePath()),
					linked.getOrDefault(finding.getId(), List.of())))
			.toList(), result.getTotalElements(), safePage, safeSize);
	}

	/** For each finding of a page, the findings of the other kind it is linked with (roadmap B8c). */
	private Map<UUID, List<FindingView.Linked>> linked(List<Finding> page) {
		if (page.isEmpty()) {
			return Map.of();
		}
		Set<UUID> ids = new HashSet<>(page.stream().map(Finding::getId).toList());
		List<FindingLink> found = links.findTouching(ids);
		if (found.isEmpty()) {
			return Map.of();
		}
		Set<UUID> others = new HashSet<>();
		found.forEach((link) -> {
			others.add(link.getCodeFindingId());
			others.add(link.getWebFindingId());
		});
		Map<UUID, Finding> byId = new java.util.HashMap<>();
		findings.findAllById(others).forEach((finding) -> byId.put(finding.getId(), finding));
		Map<UUID, String> scanNames = new java.util.HashMap<>();
		scans.findAllById(byId.values().stream().map(Finding::getScanId).distinct().toList())
			.forEach((scan) -> scanNames.put(scan.getId(), scan.getName()));
		Map<UUID, List<FindingView.Linked>> result = new java.util.HashMap<>();
		for (FindingLink link : found) {
			for (UUID self : List.of(link.getCodeFindingId(), link.getWebFindingId())) {
				Finding other = byId.get(link.other(self));
				if (ids.contains(self) && other != null) {
					result.computeIfAbsent(self, (key) -> new ArrayList<>())
						.add(FindingView.Linked.of(other, scanNames.get(other.getScanId())));
				}
			}
		}
		return result;
	}

	/** The items of the report's list, with how many findings each has (roadmap B7). */
	@Transactional(readOnly = true)
	ThemeSummary themeSummary(UUID scanId) {
		Scan scan = scans.findById(scanId).orElseThrow(() -> new FindingException(HttpStatus.NOT_FOUND, "not_found"));
		ThemeCatalog.Theme theme = themes.orDefault(scan.getTheme());
		Map<String, Long> counts = new java.util.HashMap<>();
		long ungrouped = 0;
		for (String stored : findings.findThemeItemsByScanId(scanId)) {
			if (stored == null || stored.isBlank()) {
				ungrouped++;
				continue;
			}
			for (String id : stored.strip().split(" ")) {
				counts.merge(id, 1L, Long::sum);
			}
		}
		List<ThemeSummary.ItemCount> items = theme.list()
			.items()
			.stream()
			.filter((item) -> theme.item() == null || theme.item() == item)
			.map((item) -> new ThemeSummary.ItemCount(item.id(), item.title(), counts.getOrDefault(item.id(), 0L)))
			.toList();
		return new ThemeSummary(scan.getTheme(), theme.list().id(), theme.list().title(), theme.list().edition(), items,
				ungrouped);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<FindingSnapshot> find(UUID id) {
		return findings.findById(id).map((finding) -> {
			String source = finding.getFilePath() == null ? null
					: sources.findByScanIdAndPath(finding.getScanId(), finding.getFilePath())
						.map(SourceFile::getContent)
						.orElse(null);
			// Roadmap B7: in a scan with a theme, the item the finding belongs to
			// gives the agent a checklist. Without a theme the prompt stays as it
			// was, so benchmark results remain comparable.
			Optional<ThemeCatalog.Theme> chosen = scans.findById(finding.getScanId())
				.map(Scan::getTheme)
				.flatMap(themes::find);
			ThemeCatalog.Theme theme = chosen.orElse(null);
			Optional<ThemeCatalog.Item> item = chosen
				.flatMap((found) -> found.itemsOf(ThemeCatalog.classes(finding.getClasses())).stream().findFirst());
			return new FindingSnapshot(finding.getId(), finding.getScanId(), finding.getRuleId(), finding.getMessage(),
					finding.getSeverity(), finding.getFilePath(), finding.getStartLine(), finding.getEndLine(),
					finding.getSnippet(), source,
					item.map((found) -> theme.list().title() + " " + theme.list().edition() + ", " + found.id() + " "
							+ found.title()).orElse(null),
					item.map(ThemeCatalog.Item::checklist).orElse(List.of()), finding.getWeb());
		});
	}

	@Override
	@Transactional
	public UUID importReport(String name, InputStream sarif, InputStream sourceZip) {
		return importSarif(name, sarif, sourceZip).id();
	}

	@Override
	@Transactional(readOnly = true)
	public List<FindingSnapshot> ofReport(UUID scanId) {
		return findings.findByScanIdOrderBySeverityRankAscFilePathAscStartLineAscIdAsc(scanId, Pageable.unpaged())
			.stream()
			.map((finding) -> find(finding.getId()).orElseThrow())
			.toList();
	}

	private ScanJobService scanJobs;

	@org.springframework.beans.factory.annotation.Autowired
	void setScanJobs(@org.springframework.context.annotation.Lazy ScanJobService scanJobs) {
		this.scanJobs = scanJobs;
	}

	@Override
	public UUID scanCode(UUID projectId, String name, byte[] zip, String theme, int skipped) {
		try {
			return scanJobs.enqueue(projectId, name, zip, theme, skipped).id();
		}
		catch (FindingException ex) {
			throw new IllegalStateException(ex.code(), ex);
		}
	}

	@Override
	@Transactional(readOnly = true)
	public boolean reportExists(UUID scanId) {
		return scans.existsById(scanId);
	}

	@Override
	@Transactional(readOnly = true)
	public List<UUID> idsOfReport(UUID scanId) {
		return findings.findByScanIdOrderBySeverityRankAscFilePathAscStartLineAscIdAsc(scanId, Pageable.unpaged())
			.stream()
			.map(Finding::getId)
			.toList();
	}

	@Override
	@Transactional
	public void deleteReport(UUID scanId) {
		delete(scanId);
	}

	@Transactional
	void delete(UUID scanId) {
		requireScan(scanId);
		String name = scans.findById(scanId).map(Scan::getName).orElse(scanId.toString());
		// The database deletes the findings of the scan with it (on delete cascade).
		scans.deleteById(scanId);
		audit.record("scan.deleted", name, Map.of());
	}

	private void requireScan(UUID scanId) {
		if (!scans.existsById(scanId)) {
			throw new FindingException(HttpStatus.NOT_FOUND, "not_found");
		}
	}

	/**
	 * A report name is only shown, never used as a path. A file name from the
	 * browser like "../../x" would still look wrong: keep its last part. A name
	 * the server built (a repository like "acme/api@release/2.0") stays whole.
	 */
	static String cleanName(String fileName, boolean fromBrowser) {
		String name = fileName == null ? "" : fileName;
		if (fromBrowser) {
			name = name.replace('\\', '/');
			name = name.substring(name.lastIndexOf('/') + 1);
		}
		name = name.replaceAll("\\p{Cntrl}", "").strip();
		if (name.isEmpty()) {
			return "scan";
		}
		return name.length() <= MAX_NAME ? name : name.substring(0, MAX_NAME);
	}
}
