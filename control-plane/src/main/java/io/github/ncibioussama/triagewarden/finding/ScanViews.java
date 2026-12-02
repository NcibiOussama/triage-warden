package io.github.ncibioussama.triagewarden.finding;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

record ScanView(UUID id, UUID projectId, String name, String tool, Instant importedAt, int critical, int high,
		int medium, int low, int total, int sourceFiles) {

	static ScanView of(Scan scan) {
		int total = scan.getCriticalCount() + scan.getHighCount() + scan.getMediumCount() + scan.getLowCount();
		return new ScanView(scan.getId(), scan.getProjectId(), scan.getName(), scan.getTool(), scan.getImportedAt(),
				scan.getCriticalCount(), scan.getHighCount(), scan.getMediumCount(), scan.getLowCount(), total,
				scan.getSourceFiles());
	}
}

/** @param hasSource whether the source file of the finding was uploaded with the report */
record FindingView(UUID id, String ruleId, String message, Severity severity, String filePath, Integer startLine,
		Integer endLine, String snippet, boolean hasSource) {

	static FindingView of(Finding finding, boolean hasSource) {
		return new FindingView(finding.getId(), finding.getRuleId(), finding.getMessage(), finding.getSeverity(),
				finding.getFilePath(), finding.getStartLine(), finding.getEndLine(), finding.getSnippet(), hasSource);
	}
}

record FindingPage(List<FindingView> items, long total, int page, int size) {
}
