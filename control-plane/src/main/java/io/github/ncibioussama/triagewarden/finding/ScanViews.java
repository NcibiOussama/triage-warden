package io.github.ncibioussama.triagewarden.finding;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * @param job the scan job when the platform ran the scanners; null for an imported report
 * @param newCount findings not seen in the previous finished scan of the project; null without one
 * @param goneCount findings of that previous scan that are no longer found; null without one
 * @param theme what the scan looked for (roadmap B7), such as "owasp-top10-2025/A05"; null: everything
 */
record ScanView(UUID id, UUID projectId, String name, String tool, Instant importedAt, int critical, int high,
		int medium, int low, int total, int sourceFiles, JobView job, Integer newCount, Integer goneCount,
		String theme) {

	static ScanView of(Scan scan) {
		return of(scan, null);
	}

	static ScanView of(Scan scan, ScanJob job) {
		int total = scan.getCriticalCount() + scan.getHighCount() + scan.getMediumCount() + scan.getLowCount();
		return new ScanView(scan.getId(), scan.getProjectId(), scan.getName(), scan.getTool(), scan.getImportedAt(),
				scan.getCriticalCount(), scan.getHighCount(), scan.getMediumCount(), scan.getLowCount(), total,
				scan.getSourceFiles(), job == null ? null : JobView.of(job), scan.getNewCount(), scan.getGoneCount(),
				scan.getTheme());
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
 * @param themeItems the items of the report's list it belongs to (roadmap B7), such as ["A05"]
 */
/**
 * @param alsoFound the findings of the other kind on the same method and
 * weakness (roadmap B8c): the alerts of a code finding, or the code findings
 * of an alert
 */
record FindingView(UUID id, String ruleId, String message, Severity severity, String filePath, Integer startLine,
		Integer endLine, String snippet, boolean hasSource, boolean seenBefore, List<String> themeItems,
		Findings.WebRequest web, List<Linked> alsoFound) {

	static FindingView of(Finding finding, boolean hasSource) {
		return of(finding, hasSource, List.of());
	}

	static FindingView of(Finding finding, boolean hasSource, List<Linked> alsoFound) {
		return new FindingView(finding.getId(), finding.getRuleId(), finding.getMessage(), finding.getSeverity(),
				finding.getFilePath(), finding.getStartLine(), finding.getEndLine(), finding.getSnippet(), hasSource,
				finding.isSeenBefore(), finding.getThemeItems(), finding.getWeb(), alsoFound);
	}

	/** A linked finding, as much as the list needs to name it. */
	record Linked(UUID id, UUID scanId, String scanName, String ruleId, String filePath, Integer startLine,
			String method, String url) {

		static Linked of(Finding finding, String scanName) {
			Findings.WebRequest web = finding.getWeb();
			return new Linked(finding.getId(), finding.getScanId(), scanName, finding.getRuleId(),
					finding.getFilePath(), finding.getStartLine(), web == null ? null : web.method(),
					web == null ? null : web.url());
		}
	}
}

record FindingPage(List<FindingView> items, long total, int page, int size) {
}

/**
 * The list a report is grouped by (roadmap B7), with how many of its
 * findings belong to each item.
 *
 * @param theme what the scan looked for; null: everything (grouped by the default list)
 */
record ThemeSummary(String theme, String listId, String listTitle, String edition, List<ItemCount> items,
		long ungrouped) {

	record ItemCount(String id, String title, long count) {
	}
}

/** The lists a client can scan for, without the checklists meant for the agent. */
record ThemeListView(String id, String title, String edition, String source, List<ItemView> items) {

	record ItemView(String id, String title) {
	}

	static ThemeListView of(ThemeCatalog.ThemeList list) {
		return new ThemeListView(list.id(), list.title(), list.edition(), list.source(),
				list.items().stream().map((item) -> new ItemView(item.id(), item.title())).toList());
	}
}
