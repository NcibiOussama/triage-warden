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

	/** The findings of a report that belong to one item of its theme list (roadmap B7). */
	@org.springframework.data.jpa.repository.Query("""
			select f from Finding f where f.scanId = :scanId and f.themeItems like :pattern
			order by f.severityRank, f.filePath, f.startLine, f.id""")
	Page<Finding> findByScanIdAndItem(UUID scanId, String pattern, Pageable pageable);

	/** The items of every finding of a report, to count them (roadmap B7). */
	@org.springframework.data.jpa.repository.Query("select f.themeItems from Finding f where f.scanId = :scanId")
	List<String> findThemeItemsByScanId(UUID scanId);

	/** The tracked weaknesses of a report (roadmap B5). */
	@org.springframework.data.jpa.repository.Query(
			"select distinct f.trackedId from Finding f where f.scanId = :scanId and f.trackedId is not null")
	List<UUID> findTrackedIdsByScanId(UUID scanId);
}

interface ScanJobRepository extends JpaRepository<ScanJob, UUID> {

	/** The job of a report, only in the given organisation (a platform table: no row-level security). */
	java.util.Optional<ScanJob> findByScanIdAndOrganisationId(UUID scanId, UUID organisationId);

	List<ScanJob> findByScanIdInAndOrganisationId(java.util.Collection<UUID> scanIds, UUID organisationId);

	long countByOrganisationIdAndStatus(UUID organisationId, ScanJob.Status status);

	List<ScanJob> findByStatus(ScanJob.Status status);
}

interface ScanJobInputRepository extends JpaRepository<ScanJobInput, UUID> {
}
