package io.github.ncibioussama.triagewarden.triage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import io.github.ncibioussama.triagewarden.finding.Findings;

/**
 * When a scan finds a weakness already known in its project, the newest
 * verdict of that weakness is copied to the new finding (roadmap B5): the
 * reviewers do not redo their work, and its review still applies. A new
 * triage of the finding replaces the copy.
 *
 * Runs in the transaction that saves the scan: a refused import carries
 * nothing over.
 */
@Component
class CarriedVerdicts {

	private final TriageResultRepository results;

	CarriedVerdicts(TriageResultRepository results) {
		this.results = results;
	}

	@EventListener
	void carryOver(Findings.KnownFindingsFound event) {
		Set<UUID> earlierIds = new HashSet<>();
		event.earlier().values().forEach(earlierIds::addAll);
		Map<UUID, TriageResult> byFinding = new HashMap<>();
		results.findAllById(earlierIds).forEach((result) -> byFinding.put(result.getFindingId(), result));
		List<TriageResult> copies = new ArrayList<>();
		for (Map.Entry<UUID, List<UUID>> entry : event.earlier().entrySet()) {
			// The earlier findings come newest first: the newest verdict wins.
			entry.getValue()
				.stream()
				.map(byFinding::get)
				.filter(java.util.Objects::nonNull)
				.findFirst()
				.ifPresent((verdict) -> copies.add(verdict.carriedTo(entry.getKey(), event.scanId())));
		}
		results.saveAll(copies);
	}
}
