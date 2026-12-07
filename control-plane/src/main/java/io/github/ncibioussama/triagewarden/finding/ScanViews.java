package io.github.ncibioussama.triagewarden.finding;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * @param job the scan job when the platform ran the scanners; null for an imported report
 * @param newCount findings not seen in the previous finished scan of the project; null without one
 * @param goneCount findings of that previous scan that are no longer found; null without one
 */
record ScanView(UUID id, UUID projectId, String name, String tool, Instant importedAt, int critical, int high,
		int medium, int low, int total, int sourceFiles, JobView job, Integer newCount, Integer goneCount) {

	static ScanView of(Scan scan) {
		return of(scan, null);
	}

	static ScanView of(Scan scan, ScanJob job) {
		int total = scan.getCriticalCount() + scan.getHighCount() + scan.getMediumCount() + scan.getLowCount();
		return new ScanView(scan.getId(), scan.getProjectId(), scan.getName(), scan.getTool(), scan.getImportedAt(),
				scan.getCriticalCount(), scan.getHighCount(), scan.getMediumCount(), scan.getLowCount(), total,
				scan.getSourceFiles(), job == null ? null : JobView.of(job), scan.getNewCount(), scan.getGoneCount());
	}
}

/** The state of a scan job, as the console shows it. */
record JobView(ScanJob.Status status, String error, Instant createdAt, Instant startedAt, Instant finishedAt) {

	static JobView of(ScanJob job) {
		return new JobView(job.getStatus(), job.getError(), job.getCreatedAt(), job.getStartedAt(),
				job.getFinishedAt());
	}
}

/**
 * @param hasSource whether the source file of the finding was uploaded with the report
 * @param seenBefore whether the same weakness was found in an earlier scan of the project
 */
record FindingView(UUID id, String ruleId, String message, Severity severity, String filePath, Integer startLine,
		Integer endLine, String snippet, boolean hasSource, boolean seenBefore) {

	static FindingView of(Finding finding, boolean hasSource) {
		return new FindingView(finding.getId(), finding.getRuleId(), finding.getMessage(), finding.getSeverity(),
				finding.getFilePath(), finding.getStartLine(), finding.getEndLine(), finding.getSnippet(), hasSource,
				finding.isSeenBefore());
	}
}

record FindingPage(List<FindingView> items, long total, int page, int size) {
}
