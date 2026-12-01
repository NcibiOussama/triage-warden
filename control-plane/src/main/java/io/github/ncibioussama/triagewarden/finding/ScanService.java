package io.github.ncibioussama.triagewarden.finding;

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ScanService implements Findings {

	private static final int MAX_PAGE_SIZE = 200;

	private static final int MAX_NAME = 200;

	private final ScanRepository scans;

	private final FindingRepository findings;

	private final SarifParser parser;

	ScanService(ScanRepository scans, FindingRepository findings, SarifParser parser) {
		this.scans = scans;
		this.findings = findings;
		this.parser = parser;
	}

	@Transactional
	ScanView importSarif(String fileName, InputStream content) {
		SarifParser.ParsedScan parsed = parser.parse(content);
		Scan scan = new Scan(UUID.randomUUID(), cleanName(fileName), parsed.tool(), Instant.now());
		List<Finding> rows = new ArrayList<>(parsed.findings().size());
		for (SarifParser.ParsedFinding finding : parsed.findings()) {
			scan.count(finding.severity());
			rows.add(new Finding(UUID.randomUUID(), scan.getId(), finding));
		}
		scans.save(scan);
		findings.saveAll(rows);
		return ScanView.of(scan);
	}

	@Transactional(readOnly = true)
	List<ScanView> list() {
		return scans.findAllByOrderByImportedAtDesc().stream().map(ScanView::of).toList();
	}

	@Transactional(readOnly = true)
	FindingPage findings(UUID scanId, int page, int size) {
		requireScan(scanId);
		int safePage = Math.max(page, 0);
		int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
		Page<Finding> result = findings.findByScanIdOrderBySeverityRankAscFilePathAscStartLineAscIdAsc(scanId,
				PageRequest.of(safePage, safeSize));
		return new FindingPage(result.getContent().stream().map(FindingView::of).toList(), result.getTotalElements(),
				safePage, safeSize);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<FindingSnapshot> find(UUID id) {
		return findings.findById(id)
			.map((finding) -> new FindingSnapshot(finding.getId(), finding.getScanId(), finding.getRuleId(),
					finding.getMessage(), finding.getSeverity(), finding.getFilePath(), finding.getStartLine(),
					finding.getSnippet()));
	}

	@Transactional
	void delete(UUID scanId) {
		requireScan(scanId);
		// The database deletes the findings of the scan with it (on delete cascade).
		scans.deleteById(scanId);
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
