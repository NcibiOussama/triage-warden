package io.github.ncibioussama.triagewarden.finding;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface ScanRepository extends JpaRepository<Scan, UUID> {

	List<Scan> findAllByOrderByImportedAtDesc();

	List<Scan> findAllByProjectIdOrderByImportedAtDesc(UUID projectId);

	/** The newest other report of the project with DAST alerts that point to code (roadmap B8c). */
	@org.springframework.data.jpa.repository.Query("""
			select s from Scan s where s.projectId = :projectId and s.id <> :scanId and exists (
			  select 1 from Finding f where f.scanId = s.id and f.webUrl is not null and f.filePath is not null)
			order by s.importedAt desc""")
	List<Scan> findWithAlertsInProject(UUID projectId, UUID scanId, Pageable pageable);

	/** The newest other report of the project with code findings (roadmap B8c). */
	@org.springframework.data.jpa.repository.Query("""
			select s from Scan s where s.projectId = :projectId and s.id <> :scanId and exists (
			  select 1 from Finding f where f.scanId = s.id and f.webUrl is null and f.filePath is not null)
			order by s.importedAt desc""")
	List<Scan> findWithCodeFindingsInProject(UUID projectId, UUID scanId, Pageable pageable);
}

interface FindingLinkRepository extends JpaRepository<FindingLink, FindingLink.Key> {

	/** The links of some findings, whichever side they are on. */
	@org.springframework.data.jpa.repository.Query(
			"select l from FindingLink l where l.codeFindingId in :ids or l.webFindingId in :ids")
	List<FindingLink> findTouching(java.util.Collection<UUID> ids);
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

	List<Finding> findByScanId(UUID scanId);

	/**
	 * The page of a report: the findings that SAST and DAST both found first
	 * (roadmap B8c), then the most serious, then by file and line.
	 */
	@org.springframework.data.jpa.repository.Query(value = """
			select f from Finding f where f.scanId = :scanId
			order by case when exists (select 1 from FindingLink l
			  where l.codeFindingId = f.id or l.webFindingId = f.id) then 0 else 1 end,
			  f.severityRank, f.filePath, f.startLine, f.id""",
			countQuery = "select count(f) from Finding f where f.scanId = :scanId")
	Page<Finding> findPage(UUID scanId, Pageable pageable);

	/** The findings of a report that belong to one item of its theme list (roadmap B7), in the same order. */
	@org.springframework.data.jpa.repository.Query(value = """
			select f from Finding f where f.scanId = :scanId and f.themeItems like :pattern
			order by case when exists (select 1 from FindingLink l
			  where l.codeFindingId = f.id or l.webFindingId = f.id) then 0 else 1 end,
			  f.severityRank, f.filePath, f.startLine, f.id""",
			countQuery = "select count(f) from Finding f where f.scanId = :scanId and f.themeItems like :pattern")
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
