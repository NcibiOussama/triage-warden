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

	/** Deletes a report of the current organisation, with its findings and source. */
	void deleteReport(UUID scanId);

	/**
	 * A copy of a finding. Every text in it comes from outside: a scanner
	 * report or an uploaded archive.
	 *
	 * @param sourceContent the whole source file of the finding, or null when
	 * the source code was not uploaded with the report
	 */
	record FindingSnapshot(UUID id, UUID scanId, String ruleId, String message, Severity severity, String filePath,
			Integer startLine, Integer endLine, String snippet, String sourceContent) {
	}
}
