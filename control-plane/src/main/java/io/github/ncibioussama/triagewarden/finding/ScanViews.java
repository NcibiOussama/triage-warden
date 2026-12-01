package io.github.ncibioussama.triagewarden.finding;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

record ScanView(UUID id, String name, String tool, Instant importedAt, int critical, int high, int medium, int low,
		int total) {

	static ScanView of(Scan scan) {
		int total = scan.getCriticalCount() + scan.getHighCount() + scan.getMediumCount() + scan.getLowCount();
		return new ScanView(scan.getId(), scan.getName(), scan.getTool(), scan.getImportedAt(),
				scan.getCriticalCount(), scan.getHighCount(), scan.getMediumCount(), scan.getLowCount(), total);
	}
}

record FindingView(UUID id, String ruleId, String message, Severity severity, String filePath, Integer startLine,
		Integer endLine, String snippet) {

	static FindingView of(Finding finding) {
		return new FindingView(finding.getId(), finding.getRuleId(), finding.getMessage(), finding.getSeverity(),
				finding.getFilePath(), finding.getStartLine(), finding.getEndLine(), finding.getSnippet());
	}
}

record FindingPage(List<FindingView> items, long total, int page, int size) {
}
