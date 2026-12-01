package io.github.ncibioussama.triagewarden.finding;

import java.util.Optional;
import java.util.UUID;

/** How other modules read a finding. */
public interface Findings {

	Optional<FindingSnapshot> find(UUID id);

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
