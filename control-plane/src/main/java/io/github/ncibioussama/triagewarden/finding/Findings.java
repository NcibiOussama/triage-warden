package io.github.ncibioussama.triagewarden.finding;

import java.util.Optional;
import java.util.UUID;

/** How other modules read a finding. */
public interface Findings {

	Optional<FindingSnapshot> find(UUID id);

	/** A copy of a finding. Every text in it comes from a scanner report. */
	record FindingSnapshot(UUID id, UUID scanId, String ruleId, String message, Severity severity, String filePath,
			Integer startLine, String snippet) {
	}
}
