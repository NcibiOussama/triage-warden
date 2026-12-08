package io.github.ncibioussama.triagewarden.finding;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

/**
 * SAST and DAST together (roadmap B8c).
 *
 * <pre>
 * code finding   java.sqli  ProductController.java:47   CWE-89
 * DAST alert     zap.40018  GET /api/products/12 ── handled by ProductController.java:42-58   CWE-89
 *                 same file, line 47 inside 42-58, same weakness ──► linked
 * </pre>
 *
 * A new report is compared with the newest other report of the same project
 * that has findings of the other kind: the code scan with the last ZAP
 * report, or a ZAP report with the last code scan. Linked findings come
 * first in their report: two tools, two methods, the same weakness.
 */
@Component
class FindingLinker {

	/** At most this many links for one report. */
	static final int MAX_LINKS = 2000;

	/**
	 * CWE numbers that name the same weakness, as scanners use them: a SAST
	 * rule may say CWE-89 where ZAP says CWE-89 or CWE-943. Any other CWE
	 * must be the same number.
	 */
	private static final List<Set<String>> SAME_WEAKNESS = List.of(Set.of("CWE-89", "CWE-564", "CWE-943"),
			Set.of("CWE-79", "CWE-80", "CWE-83", "CWE-87"), Set.of("CWE-77", "CWE-78"),
			Set.of("CWE-22", "CWE-23", "CWE-35", "CWE-73"), Set.of("CWE-611", "CWE-776"),
			Set.of("CWE-94", "CWE-95", "CWE-917"));

	private final ScanRepository scans;

	private final FindingRepository findings;

	private final FindingLinkRepository links;

	FindingLinker(ScanRepository scans, FindingRepository findings, FindingLinkRepository links) {
		this.scans = scans;
		this.findings = findings;
		this.links = links;
	}

	/**
	 * Links the findings of a new report with those of the other kind.
	 *
	 * @return the number of links and the name of the other report; empty when
	 * there was nothing to compare with
	 */
	Optional<Map<String, Object>> link(Scan scan, List<Finding> rows) {
		List<Finding> code = rows.stream().filter(FindingLinker::isCode).toList();
		List<Finding> web = rows.stream().filter(FindingLinker::isLinkedAlert).toList();
		List<FindingLink> made = new ArrayList<>();
		String otherName = null;
		Instant now = Instant.now();
		if (!code.isEmpty()) {
			Optional<Scan> other = newest(scans.findWithAlertsInProject(scan.getProjectId(), scan.getId(),
					PageRequest.of(0, 1)));
			if (other.isPresent()) {
				otherName = other.get().getName();
				for (Finding alert : findings.findByScanId(other.get().getId())) {
					if (isLinkedAlert(alert)) {
						code.stream()
							.filter((finding) -> same(finding, alert))
							.forEach((finding) -> made.add(new FindingLink(finding.getId(), alert.getId(), now)));
					}
				}
			}
		}
		if (!web.isEmpty()) {
			Optional<Scan> other = newest(scans.findWithCodeFindingsInProject(scan.getProjectId(), scan.getId(),
					PageRequest.of(0, 1)));
			if (other.isPresent()) {
				otherName = other.get().getName();
				for (Finding finding : findings.findByScanId(other.get().getId())) {
					if (isCode(finding)) {
						web.stream()
							.filter((alert) -> same(finding, alert))
							.forEach((alert) -> made.add(new FindingLink(finding.getId(), alert.getId(), now)));
					}
				}
			}
		}
		if (otherName == null) {
			return Optional.empty();
		}
		List<FindingLink> kept = made.size() > MAX_LINKS ? made.subList(0, MAX_LINKS) : made;
		links.saveAll(kept);
		return Optional.of(Map.of("links", kept.size(), "other", otherName));
	}

	/** A finding of a code scan: a file and a line, no request. */
	static boolean isCode(Finding finding) {
		return finding.getWeb() == null && finding.getFilePath() != null && finding.getStartLine() != null;
	}

	/** A DAST alert that points to the method that handles its URL (roadmap B8b). */
	static boolean isLinkedAlert(Finding finding) {
		return finding.getWeb() != null && finding.getFilePath() != null && finding.getStartLine() != null;
	}

	/** Same file, the code line inside the alert's method, and the same weakness. */
	static boolean same(Finding code, Finding alert) {
		int start = alert.getStartLine();
		int end = alert.getEndLine() == null ? start : Math.max(start, alert.getEndLine());
		return samePath(code.getFilePath(), alert.getFilePath()) && code.getStartLine() >= start
				&& code.getStartLine() <= end && sameWeakness(code.getClasses(), alert.getClasses());
	}

	/**
	 * The report of a code scan writes "src/A.java"; the zip of a ZAP import
	 * may add its top folder: "shop-main/src/A.java".
	 */
	static boolean samePath(String a, String b) {
		String x = a.replace('\\', '/');
		String y = b.replace('\\', '/');
		return x.equals(y) || x.endsWith("/" + y) || y.endsWith("/" + x);
	}

	static boolean sameWeakness(String codeClasses, String alertClasses) {
		Set<String> code = cwes(codeClasses);
		Set<String> alert = cwes(alertClasses);
		for (String cwe : code) {
			if (alert.contains(cwe)) {
				return true;
			}
			for (Set<String> group : SAME_WEAKNESS) {
				if (group.contains(cwe) && alert.stream().anyMatch(group::contains)) {
					return true;
				}
			}
		}
		return false;
	}

	private static Set<String> cwes(String classes) {
		Set<String> found = new java.util.HashSet<>();
		for (String value : ThemeCatalog.classes(classes)) {
			if (value.startsWith("CWE-")) {
				found.add(value);
			}
		}
		return found;
	}

	private static Optional<Scan> newest(List<Scan> found) {
		return found.stream().findFirst();
	}
}
