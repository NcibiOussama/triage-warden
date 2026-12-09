package io.github.ncibioussama.triagewarden.finding;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.ncibioussama.triagewarden.activity.ActivityLog;
import io.github.ncibioussama.triagewarden.activity.ActivityLog.Level;
import io.github.ncibioussama.triagewarden.finding.ScanJob.Status;
import io.github.ncibioussama.triagewarden.organisation.AuditLog;
import io.github.ncibioussama.triagewarden.organisation.OrganisationCipher;
import io.github.ncibioussama.triagewarden.organisation.OrganisationContext;

/**
 * Scan jobs (roadmap B2): the platform runs the scanners on a client's code
 * in a separate scan worker.
 *
 * <pre>
 * client ── zip ──► enqueue: report "Queued", zip kept encrypted
 * worker ── claim ──► the oldest queued job of an organisation with none running
 *        ── input ──► the zip (one-time job token)
 *        ── heartbeat every few seconds ──► "go on" or "stop" (cancelled, timed out)
 *        ── result or failed ──► findings in the report; the zip is deleted
 * </pre>
 *
 * The worker holds no secret of any organisation: one key to claim jobs, then
 * a token per job, valid while that job runs.
 */
@Service
class ScanJobService {

	private static final Logger LOG = LoggerFactory.getLogger(ScanJobService.class);

	/** What the report says until the results tell which tools found something. */
	static final String TOOLS = "Opengrep, Trivy";

	/** The reasons a worker may give for a failure; anything else becomes "scanner_failed". */
	private static final Set<String> FAILURES = Set.of("archive_invalid", "archive_too_large", "scanner_failed",
			"result_too_large", "timed_out");

	private static final String WORKER = "scan-worker";

	private static final SecureRandom RANDOM = new SecureRandom();

	private final ScanJobRepository jobs;

	private final ScanJobInputRepository inputs;

	private final ScanService scans;

	private final SarifParser parser;

	private final OrganisationCipher cipher;

	private final ActivityLog activity;

	private final AuditLog audit;

	private final JdbcTemplate jdbc;

	private final TransactionTemplate transactions;

	private final byte[] workerKeyHash;

	private final Duration maxRun;

	private final Duration heartbeatTimeout;

	private final int maxQueued;

	ScanJobService(ScanJobRepository jobs, ScanJobInputRepository inputs, ScanService scans, SarifParser parser,
			OrganisationCipher cipher, ActivityLog activity, AuditLog audit, JdbcTemplate jdbc,
			PlatformTransactionManager transactionManager,
			@Value("${triagewarden.scan-worker.key:}") String workerKey,
			@Value("${triagewarden.scan-worker.max-seconds:600}") long maxSeconds,
			@Value("${triagewarden.scan-worker.heartbeat-timeout-seconds:60}") long heartbeatTimeoutSeconds,
			@Value("${triagewarden.scan-worker.max-queued-per-organisation:5}") int maxQueued) {
		this.jobs = jobs;
		this.inputs = inputs;
		this.scans = scans;
		this.parser = parser;
		this.cipher = cipher;
		this.activity = activity;
		this.audit = audit;
		this.jdbc = jdbc;
		this.transactions = new TransactionTemplate(transactionManager);
		this.workerKeyHash = workerKey.isBlank() ? null : sha256(workerKey);
		this.maxRun = Duration.ofSeconds(maxSeconds);
		this.heartbeatTimeout = Duration.ofSeconds(heartbeatTimeoutSeconds);
		this.maxQueued = maxQueued;
	}

	/** What a worker gets with a job: its id, its token and how long it may run. */
	record Claim(UUID jobId, String token, long maxSeconds) {
	}

	/** One scanner's results. */
	record Report(String tool, String sarif) {
	}

	boolean enabled() {
		return workerKeyHash != null;
	}

	// ----- the client (runs in the organisation of the request)

	/**
	 * Queues a scan of a zip of source code. The report appears at once, with
	 * no findings and the state "Queued".
	 */
	ScanView enqueue(UUID projectId, String fileName, byte[] zip) {
		return enqueue(projectId, fileName, zip, null);
	}

	/** @param theme what to look for (roadmap B7); null: everything */
	ScanView enqueue(UUID projectId, String fileName, byte[] zip, String theme) {
		return enqueue(projectId, fileName, zip, theme, 0);
	}

	/** @param skipped files left out because no scanner reads them (code from a Git host) */
	ScanView enqueue(UUID projectId, String fileName, byte[] zip, String theme, int skipped) {
		if (!enabled()) {
			throw new FindingException(HttpStatus.SERVICE_UNAVAILABLE, "scanning_disabled");
		}
		if (zip.length < 4 || zip[0] != 'P' || zip[1] != 'K' || zip[2] != 3 || zip[3] != 4) {
			throw FindingException.invalid("not_a_zip");
		}
		UUID organisation = currentOrganisation();
		return transactions.execute((status) -> {
			// One organisation cannot fill the queue for everyone else.
			lockOrganisation(organisation);
			if (jobs.countByOrganisationIdAndStatus(organisation, Status.QUEUED) >= maxQueued) {
				throw new FindingException(HttpStatus.TOO_MANY_REQUESTS, "too_many_scans");
			}
			Scan scan = scans.createPending(projectId, fileName, TOOLS, theme);
			ScanJob job = jobs.save(new ScanJob(UUID.randomUUID(), organisation, scan.getId(), Instant.now()));
			inputs.save(new ScanJobInput(job.getId(), cipher.encryptBytes(zip)));
			activity.record(scan.getId(), null, Level.INFO, "scan.queued", Map.of("file", scan.getName()));
			if (skipped > 0) {
				activity.record(scan.getId(), null, Level.INFO, "scan.skipped", Map.of("files", skipped));
			}
			audit.record("scan.queued", scan.getName(), Map.of("bytes", zip.length));
			return ScanView.of(scan, job);
		});
	}

	/** Stops a queued or running scan of the current organisation. */
	ScanView cancel(UUID scanId) {
		UUID organisation = currentOrganisation();
		return transactions.execute((status) -> {
			ScanJob job = jobs.findByScanIdAndOrganisationId(scanId, organisation)
				.orElseThrow(() -> new FindingException(HttpStatus.NOT_FOUND, "not_found"));
			if (job.getStatus().finished()) {
				throw new FindingException(HttpStatus.CONFLICT, "scan_finished");
			}
			end(job, Status.CANCELLED, null);
			activity.record(scanId, null, Level.INFO, "scan.cancelled", Map.of());
			audit.record("scan.cancelled", scanId.toString(), Map.of());
			return scans.view(scanId, job);
		});
	}

	// ----- the worker

	/** @return whether the key is the scan worker's key */
	boolean isWorker(String key) {
		return workerKeyHash != null && key != null && MessageDigest.isEqual(workerKeyHash, sha256(key));
	}

	/**
	 * Gives the oldest queued job to a worker: one running job per
	 * organisation at a time, never for a suspended organisation.
	 */
	Optional<Claim> claim() {
		String token = randomToken();
		return transactions.execute((status) -> {
			// One claim at a time, so two workers never start two jobs of one organisation.
			jdbc.queryForList("select pg_advisory_xact_lock(7302001)");
			List<UUID> next = jdbc.queryForList("""
					select j.id from scan_job j join organisation o on o.id = j.organisation_id
					where j.status = 'QUEUED' and o.suspended_at is null
					  and not exists (select 1 from scan_job r
					                  where r.organisation_id = j.organisation_id and r.status = 'RUNNING')
					order by j.created_at
					limit 1
					for update of j skip locked""", UUID.class);
			if (next.isEmpty()) {
				return Optional.<Claim>empty();
			}
			UUID id = next.getFirst();
			jdbc.update("""
					update scan_job set status = 'RUNNING', started_at = now(), heartbeat_at = now(), token_hash = ?
					where id = ?""", HexFormat.of().formatHex(sha256(token)), id);
			return Optional.of(new Claim(id, token, maxRun.toSeconds()));
		}).map((claim) -> {
			ScanJob job = jobs.findById(claim.jobId()).orElseThrow();
			inOrganisation(job, () -> activity.record(job.getScanId(), null, Level.INFO, "scan.started",
					Map.of("minutes", Math.max(1, maxRun.toMinutes()))));
			return claim;
		});
	}

	/** The zip of a running job, decrypted for the worker. */
	byte[] input(UUID jobId, String token) {
		ScanJob job = running(jobId, token);
		return inOrganisation(job, () -> transactions.execute((status) -> cipher
			.decryptBytes(inputs.findById(jobId).orElseThrow(() -> notRunning()).getContent())));
	}

	/** @return true: go on; false: stop now (the job was cancelled or timed out) */
	boolean heartbeat(UUID jobId, String token) {
		ScanJob job = owned(jobId, token);
		if (job.getStatus() != Status.RUNNING) {
			return false;
		}
		return transactions.execute((status) -> jdbc.update(
				"update scan_job set heartbeat_at = now() where id = ? and status = 'RUNNING'", jobId) == 1);
	}

	/** Puts the results into the report and ends the job. */
	int complete(UUID jobId, String token, List<Report> reports) {
		ScanJob job = running(jobId, token);
		List<SarifParser.ParsedScan> parsed = new ArrayList<>();
		try {
			for (Report report : reports) {
				parsed.add(parser.parse(new ByteArrayInputStream(report.sarif().getBytes(StandardCharsets.UTF_8))));
			}
		}
		catch (FindingException ex) {
			fail(jobId, token, "result_invalid");
			throw ex;
		}
		return inOrganisation(job, () -> transactions.execute((status) -> {
			ScanJob current = lockRunning(jobId);
			byte[] zip = cipher.decryptBytes(inputs.findById(jobId).orElseThrow(() -> notRunning()).getContent());
			int total = scans.fill(job.getScanId(), parsed, new ByteArrayInputStream(zip));
			for (SarifParser.ParsedScan report : parsed) {
				activity.record(job.getScanId(), null, Level.INFO, "scan.tool",
						Map.of("tool", report.tool(), "total", report.findings().size()));
			}
			end(current, Status.DONE, null);
			activity.record(job.getScanId(), null, Level.SUCCESS, "scan.finished", Map.of("total", total));
			audit.recordSystem(WORKER, "scan.finished", job.getScanId().toString(), Map.of("findings", total));
			return total;
		}));
	}

	/** Ends a job that the worker could not finish. */
	void fail(UUID jobId, String token, String reason) {
		ScanJob job = running(jobId, token);
		String code = FAILURES.contains(reason) || "result_invalid".equals(reason) ? reason : "scanner_failed";
		inOrganisation(job, () -> transactions.execute((status) -> {
			ScanJob current = lockRunning(jobId);
			boolean timedOut = "timed_out".equals(code);
			end(current, timedOut ? Status.TIMED_OUT : Status.FAILED, timedOut ? null : code);
			activity.record(job.getScanId(), null, Level.ERROR, timedOut ? "scan.timed_out" : "scan.failed",
					timedOut ? Map.of("minutes", Math.max(1, maxRun.toMinutes())) : Map.of("reason", code));
			return null;
		}));
	}

	/**
	 * Ends the running jobs whose worker went silent or that ran too long. The
	 * worker stops itself at the time limit; this catches a worker that died.
	 */
	@Scheduled(fixedDelayString = "${triagewarden.scan-worker.sweep-millis:15000}")
	void sweep() {
		expire(Instant.now());
	}

	void expire(Instant now) {
		for (ScanJob job : jobs.findByStatus(Status.RUNNING)) {
			boolean tooLong = job.getStartedAt() != null && job.getStartedAt().plus(maxRun).plusSeconds(30).isBefore(now);
			boolean silent = job.getHeartbeatAt() == null || job.getHeartbeatAt().plus(heartbeatTimeout).isBefore(now);
			if (!tooLong && !silent) {
				continue;
			}
			try {
				inOrganisation(job, () -> transactions.execute((status) -> {
					ScanJob current = jobs.findById(job.getId()).orElse(null);
					if (current == null || current.getStatus() != Status.RUNNING) {
						return null;
					}
					end(current, tooLong ? Status.TIMED_OUT : Status.FAILED, tooLong ? null : "worker_lost");
					activity.record(job.getScanId(), null, Level.ERROR, tooLong ? "scan.timed_out" : "scan.failed",
							tooLong ? Map.of("minutes", Math.max(1, maxRun.toMinutes()))
									: Map.of("reason", "worker_lost"));
					return null;
				}));
			}
			catch (RuntimeException ex) {
				LOG.warn("Could not end the scan job {}", job.getId(), ex);
			}
		}
	}

	// ----- helpers

	/** A finished job keeps no code: the zip is deleted. */
	private void end(ScanJob job, Status end, String error) {
		job.finish(end, error, Instant.now());
		jobs.save(job);
		inputs.findById(job.getId()).ifPresent(inputs::delete);
	}

	private ScanJob owned(UUID jobId, String token) {
		ScanJob job = jobs.findById(jobId).orElseThrow(ScanJobService::badToken);
		if (token == null || job.getTokenHash() == null || !MessageDigest
			.isEqual(job.getTokenHash().getBytes(StandardCharsets.US_ASCII),
					HexFormat.of().formatHex(sha256(token)).getBytes(StandardCharsets.US_ASCII))) {
			throw badToken();
		}
		return job;
	}

	private ScanJob running(UUID jobId, String token) {
		ScanJob job = owned(jobId, token);
		if (job.getStatus() != Status.RUNNING) {
			throw notRunning();
		}
		return job;
	}

	/** Reads the job again under a lock: a cancel may have come in meanwhile. */
	private ScanJob lockRunning(UUID jobId) {
		jdbc.queryForList("select id from scan_job where id = ? for update", jobId);
		ScanJob job = jobs.findById(jobId).orElseThrow(ScanJobService::notRunning);
		if (job.getStatus() != Status.RUNNING) {
			throw notRunning();
		}
		return job;
	}

	private void lockOrganisation(UUID organisation) {
		jdbc.queryForList("select pg_advisory_xact_lock(hashtext(?))", "scan-queue:" + organisation);
	}

	/** Runs work as the organisation of a job: its key, its rows, its log. */
	private static <T> T inOrganisation(ScanJob job, java.util.function.Supplier<T> work) {
		try (OrganisationContext.Scope scope = OrganisationContext.enter(job.getOrganisationId())) {
			return work.get();
		}
	}

	private static void inOrganisation(ScanJob job, Runnable work) {
		inOrganisation(job, () -> {
			work.run();
			return null;
		});
	}

	private static UUID currentOrganisation() {
		return OrganisationContext.current().orElseThrow(() -> new FindingException(HttpStatus.FORBIDDEN, "forbidden"));
	}

	private static FindingException badToken() {
		return new FindingException(HttpStatus.UNAUTHORIZED, "invalid_token");
	}

	private static FindingException notRunning() {
		return new FindingException(HttpStatus.CONFLICT, "job_not_running");
	}

	private static String randomToken() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private static byte[] sha256(String value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}
}
