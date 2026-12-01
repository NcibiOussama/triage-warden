package io.github.ncibioussama.triagewarden.finding;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface ScanRepository extends JpaRepository<Scan, UUID> {

	List<Scan> findAllByOrderByImportedAtDesc();
}

interface FindingRepository extends JpaRepository<Finding, UUID> {

	/** The most serious first, then by file and line, so the order is stable. */
	Page<Finding> findByScanIdOrderBySeverityRankAscFilePathAscStartLineAscIdAsc(UUID scanId, Pageable pageable);
}
