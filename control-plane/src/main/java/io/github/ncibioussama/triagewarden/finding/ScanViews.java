package io.github.ncibioussama.triagewarden.finding;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** @param job the scan job when the platform ran the scanners; null for an imported report */
record ScanView(UUID id, UUID projectId, String name, String tool, Instant importedAt, int critical, int high,
		int medium, int low, int total, int sourceFiles, JobView job) {

	static ScanView of(Scan scan) {
		return of(scan, null);
	}

	static ScanView of(Scan scan, ScanJob job) {
		int total = scan.getCriticalCount() + scan.getHighCount() + scan.getMediumCount() + scan.getLowCount();
		return new ScanView(scan.getId(), scan.getProjectId(), scan.getName(), scan.getTool(), scan.getImportedAt(),
				scan.getCriticalCount(), scan.getHighCount(), scan.getMediumCount(), scan.getLowCount(), total,
				scan.getSourceFiles(), job == null ? null : JobView.of(job));
	}
}

/** The state of a scan job, as the console shows it. */
record JobView(ScanJob.Status status, String error, Instant createdAt, Instant startedAt, Instant finishedAt) {

	static JobView of(ScanJob job) {
		return new JobView(job.getStatus(), job.getError(), job.getCreatedAt(), job.getStartedAt(),
				job.getFinishedAt());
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
