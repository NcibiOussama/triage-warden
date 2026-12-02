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
		return importSarif(null, fileName, content, sourceZip);
	}

	/**
	 * @param projectId the project of the report; null: the first project of
	 * the organisation, made if there is none
	 */
	@Transactional
	ScanView importSarif(UUID projectId, String fileName, InputStream content, InputStream sourceZip) {
		UUID project = projects.forImport(projectId);
		SarifParser.ParsedScan parsed = parser.parse(content);
		Scan scan = new Scan(UUID.randomUUID(), project, cleanName(fileName), parsed.tool(), Instant.now());
		List<Finding> rows = new ArrayList<>(parsed.findings().size());
		Set<String> paths = new HashSet<>();
		for (SarifParser.ParsedFinding finding : parsed.findings()) {
			scan.count(finding.severity());
			rows.add(new Finding(UUID.randomUUID(), scan.getId(), finding));
			if (finding.filePath() != null) {
				paths.add(finding.filePath());
			}
		}
		List<SourceFile> files = new ArrayList<>();
		if (sourceZip != null) {
			for (Map.Entry<String, String> file : archive.read(sourceZip, paths).entrySet()) {
				files.add(new SourceFile(UUID.randomUUID(), scan.getId(), file.getKey(), file.getValue()));
			}
		}
		scan.setSourceFiles(files.size());
		scans.save(scan);
		findings.saveAll(rows);
		sources.saveAll(files);
		// In the same transaction: a refused import leaves no log behind.
		activity.record(scan.getId(), null, Level.INFO, "import.parsed",
				Map.of("file", scan.getName(), "tool", scan.getTool(), "total", rows.size()));
		if (sourceZip != null) {
			activity.record(scan.getId(), null, Level.INFO, "import.source",
					Map.of("kept", files.size(), "wanted", paths.size()));
		}
		else {
			activity.record(scan.getId(), null, Level.INFO, "import.no_source", Map.of());
		}
		audit.record("scan.imported", scan.getName(),
				Map.of("tool", scan.getTool(), "findings", rows.size(), "sourceFiles", files.size()));
		return ScanView.of(scan);
	}

	@Transactional(readOnly = true)
	List<ScanView> list() {
		return scans.findAllByOrderByImportedAtDesc().stream().map(ScanView::of).toList();
	}

	@Transactional(readOnly = true)
	List<ScanView> list(UUID projectId) {
		return projectId == null ? list()
				: scans.findAllByProjectIdOrderByImportedAtDesc(projectId).stream().map(ScanView::of).toList();
	}

	@Transactional(readOnly = true)
	FindingPage findings(UUID scanId, int page, int size) {
		requireScan(scanId);
		int safePage = Math.max(page, 0);
		int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
		Page<Finding> result = findings.findByScanIdOrderBySeverityRankAscFilePathAscStartLineAscIdAsc(scanId,
				PageRequest.of(safePage, safeSize));
		Set<String> withSource = new HashSet<>(sources.findPathsByScanId(scanId));
		return new FindingPage(
				result.getContent()
					.stream()
					.map((finding) -> FindingView.of(finding, withSource.contains(finding.getFilePath())))
					.toList(),
				result.getTotalElements(), safePage, safeSize);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<FindingSnapshot> find(UUID id) {
		return findings.findById(id).map((finding) -> {
			String source = finding.getFilePath() == null ? null
					: sources.findByScanIdAndPath(finding.getScanId(), finding.getFilePath())
						.map(SourceFile::getContent)
						.orElse(null);
			return new FindingSnapshot(finding.getId(), finding.getScanId(), finding.getRuleId(), finding.getMessage(),
					finding.getSeverity(), finding.getFilePath(), finding.getStartLine(), finding.getEndLine(),
					finding.getSnippet(), source);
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
	 * The file name comes from the browser. It is only shown, never used as a
	 * path, but a name like "../../x" would still look wrong: keep the last part.
	 */
	private static String cleanName(String fileName) {
		String name = fileName == null ? "" : fileName.replace('\\', '/');
		name = name.substring(name.lastIndexOf('/') + 1).replaceAll("\\p{Cntrl}", "").strip();
		if (name.isEmpty()) {
			return "scan";
		}
		return name.length() <= MAX_NAME ? name : name.substring(0, MAX_NAME);
	}
}
