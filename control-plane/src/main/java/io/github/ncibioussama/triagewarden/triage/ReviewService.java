package io.github.ncibioussama.triagewarden.triage;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.ncibioussama.triagewarden.organisation.AuditLog;
import io.github.ncibioussama.triagewarden.triage.TriageService.TriageException;

/**
 * Reviewers confirm or correct the verdicts of the models, and each
 * organisation sees how often each model was right on its own findings.
 *
 * The reviewer gives the right answer: a real vulnerability or not one.
 * "Confirmed" means the model said the same. The worst error, a missed real
 * vulnerability, is counted on its own.
 */
@Service
class ReviewService {

	private final TriageResultRepository results;

	private final JdbcTemplate jdbc;

	private final AuditLog audit;

	ReviewService(TriageResultRepository results, JdbcTemplate jdbc, AuditLog audit) {
		this.results = results;
		this.jdbc = jdbc;
		this.audit = audit;
	}

	/** The newest review of a verdict. */
	record Review(Verdict correctVerdict, boolean confirmed, String reviewer, Instant at) {
	}

	/** How often a model was right, on the reviewed verdicts of the organisation. */
	record ModelAccuracy(String model, String providerName, long reviewed, long confirmed, long missedVulnerabilities,
			long falseAlarms, long undecided) {
	}

	@Transactional
	Review review(UUID findingId, Verdict correctVerdict) {
		if (correctVerdict == null || correctVerdict == Verdict.NEEDS_REVIEW) {
			throw new TriageException(HttpStatus.BAD_REQUEST, "correct_verdict_invalid");
		}
		TriageResult result = results.findById(findingId)
			.orElseThrow(() -> new TriageException(HttpStatus.NOT_FOUND, "no_verdict"));
		TriageResult.TriageView verdict = result.view();
		String reviewer = reviewerName();
		jdbc.update("""
				insert into verdict_review (finding_id, verdict_at, provider_name, model, model_verdict, confidence,
				                            correct_verdict, reviewer_subject, reviewer_name)
				values (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
				verdict.originFindingId(), Timestamp.from(verdict.createdAt()), verdict.providerName(), verdict.model(),
				verdict.verdict().name(), verdict.confidence(), correctVerdict.name(), reviewerSubject(), reviewer);
		boolean confirmed = verdict.verdict() == correctVerdict;
		audit.record("verdict.reviewed", verdict.model(), Map.of("finding", findingId.toString(), "verdict",
				verdict.verdict().name(), "correct", correctVerdict.name(), "confirmed", confirmed));
		return new Review(correctVerdict, confirmed, reviewer, Instant.now());
	}

	/** The newest review of each current verdict, by finding id. */
	Map<UUID, Review> currentReviews(Collection<TriageResult.TriageView> verdicts) {
		Map<UUID, Review> reviews = new HashMap<>();
		if (verdicts.isEmpty()) {
			return reviews;
		}
		// Reviews are kept against the finding the model looked at, so a verdict
		// carried over from an earlier scan keeps its review (roadmap B5).
		Map<UUID, List<TriageResult.TriageView>> byOrigin = new HashMap<>();
		verdicts.forEach((verdict) -> byOrigin.computeIfAbsent(verdict.originFindingId(), (key) -> new java.util.ArrayList<>())
			.add(verdict));
		jdbc.query("""
				select distinct on (finding_id, verdict_at) finding_id, verdict_at, correct_verdict, reviewer_name, at
				from verdict_review where finding_id = any (?::uuid[])
				order by finding_id, verdict_at, id desc""", (row) -> {
			UUID origin = row.getObject("finding_id", UUID.class);
			for (TriageResult.TriageView verdict : byOrigin.getOrDefault(origin, List.of())) {
				// A review of an older verdict does not apply to a new triage.
				if (verdict.createdAt().equals(row.getTimestamp("verdict_at").toInstant())) {
					Verdict correct = Verdict.valueOf(row.getString("correct_verdict"));
					reviews.put(verdict.findingId(), new Review(correct, correct == verdict.verdict(),
							row.getString("reviewer_name"), row.getTimestamp("at").toInstant()));
				}
			}
		}, (Object) byOrigin.keySet().stream().map(UUID::toString).toArray(String[]::new));
		return reviews;
	}

	List<ModelAccuracy> accuracy() {
		return jdbc.query("""
				with newest as (
				    select distinct on (finding_id, verdict_at) *
				    from verdict_review order by finding_id, verdict_at, id desc
				)
				select model, min(provider_name) as provider_name, count(*) as reviewed,
				       count(*) filter (where model_verdict = correct_verdict) as confirmed,
				       count(*) filter (where model_verdict = 'FALSE_POSITIVE' and correct_verdict = 'TRUE_POSITIVE')
				           as missed,
				       count(*) filter (where model_verdict = 'TRUE_POSITIVE' and correct_verdict = 'FALSE_POSITIVE')
				           as false_alarms,
				       count(*) filter (where model_verdict = 'NEEDS_REVIEW') as undecided
				from newest group by model order by reviewed desc, model""",
				(row, n) -> new ModelAccuracy(row.getString("model"), row.getString("provider_name"),
						row.getLong("reviewed"), row.getLong("confirmed"), row.getLong("missed"),
						row.getLong("false_alarms"), row.getLong("undecided")));
	}

	private static String reviewerName() {
		if (SecurityContextHolder.getContext().getAuthentication() != null
				&& SecurityContextHolder.getContext().getAuthentication().getPrincipal() instanceof OidcUser user) {
			return user.getEmail() != null ? user.getEmail() : user.getPreferredUsername();
		}
		return "unknown";
	}

	private static String reviewerSubject() {
		if (SecurityContextHolder.getContext().getAuthentication() != null
				&& SecurityContextHolder.getContext().getAuthentication().getPrincipal() instanceof OidcUser user) {
			return user.getSubject();
		}
		return null;
	}
}
