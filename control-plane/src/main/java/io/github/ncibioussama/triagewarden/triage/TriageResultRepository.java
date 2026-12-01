package io.github.ncibioussama.triagewarden.triage;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface TriageResultRepository extends JpaRepository<TriageResult, UUID> {

	List<TriageResult> findByScanId(UUID scanId);
}
