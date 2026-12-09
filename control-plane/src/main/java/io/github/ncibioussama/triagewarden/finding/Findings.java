package io.github.ncibioussama.triagewarden.finding;

import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** How other modules read a finding. */
public interface Findings {

	Optional<FindingSnapshot> find(UUID id);

	/**
	 * Imports a report in the current organisation, as the console does.
	 *
	 * @param sourceZip the source code as a zip, or null
	 * @return the id of the new report
	 */
	UUID importReport(String name, InputStream sarif, InputStream sourceZip);

	/** All findings of a report of the current organisation. */
	List<FindingSnapshot> ofReport(UUID scanId);

	/**
	 * Queues a scan of source code, as "Scan my code" does (roadmap B2), for
	 * code fetched from a Git host (B4).
	 *
	 * @param projectId the project, or null for the first one
	 * @param name the name of the report, such as "owner/repo@main"
	 * @param zip the code as a zip
	 * @param theme what to look for (roadmap B7), see {@link ThemeCatalog}; null: everything
	 * @param skipped files left out of the zip because no scanner reads them
	 *        (images, documents...); said in the activity log when not 0
	 * @return the id of the new report
	 * @throws IllegalStateException with the refusal code when the scan is refused
	 */
	UUID scanCode(UUID projectId, String name, byte[] zip, String theme, int skipped);

	/** Whether the report exists in the current organisation. */
	boolean reportExists(UUID scanId);

	/**
	 * The ids of the findings of a report, the most serious first: cheaper
	 * than {@link #ofReport} when each one is read later on its own.
	 */
	List<UUID> idsOfReport(UUID scanId);

	/** Deletes a report of the current organisation, with its findings and source. */
	void deleteReport(UUID scanId);

	/**
	 * Published when a scan found weaknesses already known in its project
	 * (roadmap B5), in the transaction that saves the scan, so the verdicts of
	 * the earlier findings can be carried over.
	 *
	 * @param earlier for each new finding, the earlier findings of the same
	 * weakness, newest first
	 */
	record KnownFindingsFound(UUID scanId, java.util.Map<UUID, List<UUID>> earlier) {
	}

	/**
	 * A copy of a finding. Every text in it comes from outside: a scanner
	 * report or an uploaded archive.
	 *
	 * @param sourceContent the whole source file of the finding, or null when
	 * the source code was not uploaded with the report
	 * @param focus the item of the theme list it belongs to (roadmap B7), such
	 * as "OWASP Top 10 2025, A05 Injection"; null when none. Our text, not the report's.
	 * @param checklist what to check for that item; our text, not the report's
	 * @param web the request of a dynamic scan (roadmap B8), or null for a code scan
	 */
	record FindingSnapshot(UUID id, UUID scanId, String ruleId, String message, Severity severity, String filePath,
			Integer startLine, Integer endLine, String snippet, String sourceContent, String focus,
			List<String> checklist, WebRequest web) {
	}

	/**
	 * What a dynamic scanner (DAST, such as ZAP) sent to the running
	 * application and saw in its answer (roadmap B8). Every field comes from
	 * the report: the URL is shown, never opened.
	 *
	 * @param method the HTTP method, such as "GET"
	 * @param url the address that was attacked
	 * @param param the parameter the attack went into, or null
	 * @param attack what the scanner sent, or null
	 * @param evidence what in the answer showed the weakness, or null
	 */
	record WebRequest(String method, String url, String param, String attack, String evidence) {
	}
}
