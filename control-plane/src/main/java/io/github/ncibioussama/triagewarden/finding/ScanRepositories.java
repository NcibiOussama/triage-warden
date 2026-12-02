package io.github.ncibioussama.triagewarden.finding;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface ScanRepository extends JpaRepository<Scan, UUID> {

	List<Scan> findAllByOrderByImportedAtDesc();

	List<Scan> findAllByProjectIdOrderByImportedAtDesc(UUID projectId);
}

interface SourceFileRepository extends JpaRepository<SourceFile, UUID> {

	java.util.Optional<SourceFile> findByScanIdAndPath(UUID scanId, String path);

	/** Only the paths: the contents can be large. */
	@org.springframework.data.jpa.repository.Query("select s.path from SourceFile s where s.scanId = :scanId")
	List<String> findPathsByScanId(UUID scanId);
}

interface FindingRepository extends JpaRepository<Finding, UUID> {

	/** The most serious first, then by file and line, so the order is stable. */
	Page<Finding> findByScanIdOrderBySeverityRankAscFilePathAscStartLineAscIdAsc(UUID scanId, Pageable pageable);
}
