package io.github.ncibioussama.triagewarden.triage;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;

import io.github.ncibioussama.triagewarden.activity.ActivityLog;
import io.github.ncibioussama.triagewarden.activity.ActivityLog.Level;
import io.github.ncibioussama.triagewarden.finding.Findings;
import io.github.ncibioussama.triagewarden.organisation.AuditLog;
import io.github.ncibioussama.triagewarden.organisation.OrganisationContext;
import io.github.ncibioussama.triagewarden.triage.TriageService.TriageException;

/**
 * Triages a whole report (roadmap B6): every finding without a verdict, the
 * most serious first, one after the other in the background. Findings that
 * already have a verdict (triaged by hand, or kept from an earlier scan by
 * B5) are skipped, so a new scan only costs tokens for what is new.
 *
 * <pre>
 * Triage all ─► batch RUNNING ─► for each finding without a verdict:
 *                  stop asked?            ─► STOPPED
 *                  triage (same path as one click)
 *                  budget gone, no usable provider ─► FAILED (every next call would fail too)
 *                  5 errors in a row      ─► FAILED
 *               ─► DONE
 * </pre>
 *
 * One batch at a time per organisation: each one spends LLM tokens.
 */
@Service
class BatchTriageService {

	private static final Logger LOG = LoggerFactory.getLogger(BatchTriageService.class);

	/** Errors that every next finding would hit too: the batch ends at once. */
	private static final Set<String> FATAL = Set.of("budget_exceeded", "no_provider", "model_blocked",
			"model_unconfirmed", "provider_address_refused", "not_found");

	private static final int MAX_ERRORS_IN_A_ROW = 5;

	/** How the console sees a batch. error: why it ended early, or null. */
	record BatchView(UUID id, UUID scanId, String status, String error, int total, int done, int failed,
			boolean stopRequested, String startedBy, Instant createdAt, Instant finishedAt) {
	}

	private final Findings findings;

	private final TriageService triage;

	private final TriageResultRepository results;

	private final JdbcTemplate jdbc;

	private final ActivityLog activity;

	private final AuditLog audit;

	private final Executor executor;

	BatchTriageService(Findings findings, TriageService triage, TriageResultRepository results, JdbcTemplate jdbc,
			ActivityLog activity, AuditLog audit, @Qualifier("triageBatchExecutor") Executor executor) {
		this.findings = findings;
		this.triage = triage;
		this.results = results;
		this.jdbc = jdbc;
		this.activity = activity;
		this.audit = audit;
		this.executor = executor;
	}

	/** Starts a batch on a report of the current organisation. Not in a transaction: the row must be seen at once. */
	BatchView start(UUID scanId, String language) {
		UUID organisation = OrganisationContext.current().orElseThrow();
		if (!findings.reportExists(scanId)) {
			throw new TriageException(HttpStatus.NOT_FOUND, "not_found");
		}
		Set<UUID> withVerdict = new HashSet<>();
		results.findByScanId(scanId).forEach((result) -> withVerdict.add(result.getFindingId()));
		List<UUID> todo = findings.idsOfReport(scanId).stream().filter((id) -> !withVerdict.contains(id)).toList();
		if (todo.isEmpty()) {
			throw new TriageException(HttpStatus.CONFLICT, "nothing_to_triage");
		}
		Authentication actor = SecurityContextHolder.getContext().getAuthentication();
		UUID batchId = UUID.randomUUID();
		try {
			jdbc.update("""
					insert into triage_batch (id, organisation_id, scan_id, status, total, started_by, created_at)
					values (?, ?, ?, 'RUNNING', ?, ?, ?)""", batchId, organisation, scanId, todo.size(), name(actor),
					Timestamp.from(Instant.now()));
		}
		catch (DuplicateKeyException ex) {
			throw new TriageException(HttpStatus.CONFLICT, "batch_running");
		}
		activity.record(scanId, null, Level.INFO, "batch.started", Map.of("total", todo.size()));
		audit.record("triage.batch_started", scanId.toString(), Map.of("findings", todo.size()));
		String lang = "fr".equals(language) ? "fr" : "en";
		try {
			executor.execute(() -> run(batchId, organisation, scanId, todo, lang, actor));
		}
		catch (TaskRejectedException ex) {
			finish(batchId, organisation, scanId, "FAILED", "busy");
			throw new TriageException(HttpStatus.SERVICE_UNAVAILABLE, "busy");
		}
		return latest(scanId).orElseThrow();
	}

	/** Asks the running batch of a report to stop after the finding it is on. */
	BatchView stop(UUID scanId) {
		UUID organisation = OrganisationContext.current().orElseThrow();
		int changed = jdbc.update("""
				update triage_batch set stop_requested = true
				where scan_id = ? and organisation_id = ? and status = 'RUNNING'""", scanId, organisation);
		if (changed == 0) {
			throw new TriageException(HttpStatus.CONFLICT, "no_batch_running");
		}
		audit.record("triage.batch_stopped", scanId.toString(), Map.of());
		return latest(scanId).orElseThrow();
	}

	/** The newest batch of a report of the current organisation. */
	Optional<BatchView> latest(UUID scanId) {
		UUID organisation = OrganisationContext.current().orElseThrow();
		return jdbc.query("""
				select id, scan_id, status, error, total, done, failed, stop_requested, started_by, created_at, finished_at
				from triage_batch where scan_id = ? and organisation_id = ?
				order by created_at desc limit 1""", (row, n) -> new BatchView(row.getObject("id", UUID.class),
				row.getObject("scan_id", UUID.class), row.getString("status"), row.getString("error"),
				row.getInt("total"), row.getInt("done"), row.getInt("failed"), row.getBoolean("stop_requested"),
				row.getString("started_by"), row.getTimestamp("created_at").toInstant(),
				row.getTimestamp("finished_at") == null ? null : row.getTimestamp("finished_at").toInstant()),
				scanId, organisation)
			.stream()
			.findFirst();
	}

	/**
	 * A batch that was running when the control plane stopped will not go on:
	 * it is marked as interrupted, so a new one can be started.
	 */
	@EventListener(ApplicationReadyEvent.class)
	void interruptLeftovers() {
		int count = jdbc.update("""
				update triage_batch set status = 'INTERRUPTED', finished_at = now() where status = 'RUNNING'""");
		if (count > 0) {
			LOG.info("{} report triage(s) interrupted by a restart", count);
		}
	}

	/** In a background thread, as the organisation and the user who started the batch. */
	void run(UUID batchId, UUID organisation, UUID scanId, List<UUID> todo, String language, Authentication actor) {
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(actor);
		SecurityContextHolder.setContext(context);
		try (OrganisationContext.Scope scope = OrganisationContext.enter(organisation)) {
			String end = "DONE";
			String error = null;
			int errorsInRow = 0;
			for (UUID findingId : todo) {
				if (stopRequested(batchId, organisation)) {
					end = "STOPPED";
					break;
				}
				if (results.existsById(findingId)) {
					// Triaged by hand while the batch ran: nothing to spend.
					count(batchId, organisation, "done");
					continue;
				}
				try {
					triage.triage(findingId, language);
					errorsInRow = 0;
					count(batchId, organisation, "done");
				}
				catch (TriageException ex) {
					if (FATAL.contains(ex.code())) {
						end = "FAILED";
						error = ex.code();
						break;
					}
					count(batchId, organisation, "failed");
					if (++errorsInRow >= MAX_ERRORS_IN_A_ROW) {
						end = "FAILED";
						error = "too_many_errors";
						break;
					}
				}
				catch (RuntimeException ex) {
					LOG.warn("Triage of finding {} in batch {} failed", findingId, batchId, ex);
					count(batchId, organisation, "failed");
					if (++errorsInRow >= MAX_ERRORS_IN_A_ROW) {
						end = "FAILED";
						error = "too_many_errors";
						break;
					}
				}
			}
			finish(batchId, organisation, scanId, end, error);
		}
		catch (RuntimeException ex) {
			LOG.warn("Report triage {} ended with an error", batchId, ex);
			try (OrganisationContext.Scope scope = OrganisationContext.enter(organisation)) {
				finish(batchId, organisation, scanId, "FAILED", "batch_failed");
			}
		}
		finally {
			SecurityContextHolder.clearContext();
		}
	}

	private boolean stopRequested(UUID batchId, UUID organisation) {
		List<Boolean> stop = jdbc.queryForList(
				"select stop_requested from triage_batch where id = ? and organisation_id = ?", Boolean.class, batchId,
				organisation);
		// No row: the report was deleted, and its batch with it.
		return stop.isEmpty() || stop.get(0);
	}

	private void count(UUID batchId, UUID organisation, String column) {
		String sql = "done".equals(column)
				? "update triage_batch set done = done + 1 where id = ? and organisation_id = ?"
				: "update triage_batch set failed = failed + 1 where id = ? and organisation_id = ?";
		jdbc.update(sql, batchId, organisation);
	}

	private void finish(UUID batchId, UUID organisation, UUID scanId, String status, String error) {
		int changed = jdbc.update("""
				update triage_batch set status = ?, error = ?, finished_at = now()
				where id = ? and organisation_id = ? and status = 'RUNNING'""", status, error, batchId, organisation);
		if (changed == 0) {
			return;
		}
		Map<String, Object> counts = jdbc.queryForMap("select total, done, failed from triage_batch where id = ?",
				batchId);
		Level level = "DONE".equals(status) ? Level.SUCCESS : "STOPPED".equals(status) ? Level.INFO : Level.ERROR;
		Map<String, Object> params = new java.util.HashMap<>(counts);
		if (error != null) {
			params.put("reason", error);
		}
		activity.record(scanId, null, level, "batch." + status.toLowerCase(java.util.Locale.ROOT), params);
		audit.record("triage.batch_" + status.toLowerCase(java.util.Locale.ROOT), scanId.toString(), params);
	}

	private static String name(Authentication actor) {
		if (actor != null && actor.getPrincipal() instanceof OidcUser user) {
			return user.getEmail() != null ? user.getEmail() : user.getPreferredUsername();
		}
		return "unknown";
	}

	/** Four reports at a time across all organisations; each one is a long series of LLM calls. */
	@Configuration(proxyBeanMethods = false)
	static class Runner {

		@Bean(name = "triageBatchExecutor")
		Executor triageBatchExecutor() {
			ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
			executor.setCorePoolSize(4);
			executor.setMaxPoolSize(4);
			executor.setQueueCapacity(100);
			executor.setThreadNamePrefix("triage-batch-");
			executor.initialize();
			return executor;
		}
	}
}
