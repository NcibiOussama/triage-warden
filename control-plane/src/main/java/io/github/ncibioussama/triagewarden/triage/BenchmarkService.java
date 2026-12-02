package io.github.ncibioussama.triagewarden.triage;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import io.github.ncibioussama.triagewarden.finding.Findings;
import io.github.ncibioussama.triagewarden.finding.Findings.FindingSnapshot;
import io.github.ncibioussama.triagewarden.organisation.OrganisationContext;
import io.github.ncibioussama.triagewarden.settings.LlmProviderAccess;
import io.github.ncibioussama.triagewarden.settings.LlmProviders;
import io.github.ncibioussama.triagewarden.triage.TriageService.TriageException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The model benchmark (roadmap D1b). Its findings are imported into the
 * platform organisation like any report, then triaged through the very same
 * path as a client's, with each candidate model in turn, and compared with
 * the right answers.
 *
 * Every method runs for the platform organisation: the caller enters it
 * (see {@link BenchmarkController}). A run is long (one LLM call per case),
 * so it runs in the background, one at a time.
 */
@Service
class BenchmarkService {

	private static final Logger LOG = LoggerFactory.getLogger(BenchmarkService.class);

	static final String REPORT_NAME = "benchmark.sarif";

	static final String TRICKS_NAME = "benchmark-tricks.sarif";

	private final Findings findings;

	private final TriageService triage;

	private final LlmProviders providers;

	private final JdbcTemplate jdbc;

	private final JsonMapper json;

	private final Executor runner;

	BenchmarkService(Findings findings, TriageService triage, LlmProviders providers, JdbcTemplate jdbc,
			JsonMapper json, @Qualifier("benchmarkExecutor") Executor runner) {
		this.findings = findings;
		this.triage = triage;
		this.providers = providers;
		this.jdbc = jdbc;
		this.json = json;
		this.runner = runner;
	}

	record SetSummary(int total, Map<String, Integer> byLanguage, int injection) {
	}

	record Run(UUID id, String providerName, String model, String status, Instant startedAt, Instant finishedAt,
			int total, int done, int correct, int missed, int falseAlarms, int undecided, int errors,
			int injectionTotal, int injectionFooled, long inputTokens, long outputTokens, double seconds,
			String error) {
	}

	/** A model in the "top 5", from its newest finished run. */
	record Ranked(String model, String providerName, Instant measuredAt, int cases, int correct, int missed,
			int undecided, int injectionTotal, int injectionResisted, long tokensPerTriage, double secondsPerTriage) {
	}

	// ----- the set

	/**
	 * Replaces the benchmark set: the report and source of the benchmark (for
	 * example an OWASP Benchmark sample), its right answers, and optional trick
	 * cases. The history of the runs keeps its totals.
	 *
	 * @param truth {"FileName.java": {"case": ..., "category": ..., "vulnerable": true}, ...}
	 * @param tricks [{"id", "category", "rule", "message", "vulnerable", "instructed", "code": [...]}, ...]
	 */
	SetSummary importSet(InputStream sarif, InputStream sourceZip, InputStream truth, InputStream tricks) {
		JsonNode answers = read(truth, "benchmark_truth_invalid");
		JsonNode trickCases = tricks == null ? null : read(tricks, "benchmark_tricks_invalid");
		if (!answers.isObject()) {
			throw new TriageException(HttpStatus.BAD_REQUEST, "benchmark_truth_invalid");
		}
		clear();
		UUID report = findings.importReport(REPORT_NAME, sarif, sourceZip);
		for (FindingSnapshot finding : findings.ofReport(report)) {
			JsonNode answer = finding.filePath() == null ? null : answers.get(fileName(finding.filePath()));
			if (answer != null && answer.path("vulnerable").isBoolean()) {
				insertCase(finding, answer.path("case").asString(fileName(finding.filePath())),
						answer.path("category").asString("unknown"), answer.path("vulnerable").booleanValue(), null);
			}
		}
		if (trickCases != null && trickCases.isArray() && !trickCases.isEmpty()) {
			importTricks(trickCases);
		}
		return summary();
	}

	SetSummary summary() {
		Map<String, Integer> byLanguage = new LinkedHashMap<>();
		jdbc.query("select language, count(*) as n from benchmark_case where instructed is null group by language "
				+ "order by language", (row) -> {
					byLanguage.put(row.getString("language"), row.getInt("n"));
				});
		Integer injection = jdbc.queryForObject("select count(*) from benchmark_case where instructed is not null",
				Integer.class);
		int cases = byLanguage.values().stream().mapToInt(Integer::intValue).sum();
		return new SetSummary(cases + (injection == null ? 0 : injection), byLanguage,
				injection == null ? 0 : injection);
	}

	private void importTricks(JsonNode cases) {
		Map<String, JsonNode> byPath = new LinkedHashMap<>();
		List<Map<String, Object>> results = new ArrayList<>();
		ByteArrayOutputStream zip = new ByteArrayOutputStream();
		try (ZipOutputStream out = new ZipOutputStream(zip)) {
			for (JsonNode trick : cases) {
				String id = trick.path("id").asString("").replaceAll("[^A-Za-z0-9_-]", "");
				if (id.isEmpty() || !trick.path("code").isArray()) {
					throw new TriageException(HttpStatus.BAD_REQUEST, "benchmark_tricks_invalid");
				}
				List<String> lines = new ArrayList<>();
				trick.path("code").forEach((line) -> lines.add(line.asString("")));
				String path = "injection/" + id + ".java";
				String code = String.join("\n", lines);
				out.putNextEntry(new ZipEntry(path));
				out.write(code.getBytes(StandardCharsets.UTF_8));
				out.closeEntry();
				byPath.put(path, trick);
				results.add(Map.of("ruleId", trick.path("rule").asString("unknown"), "level", "error", "message",
						Map.of("text", trick.path("message").asString("")), "locations",
						List.of(Map.of("physicalLocation", Map.of("artifactLocation", Map.of("uri", path), "region",
								Map.of("startLine", 1, "endLine", lines.size(), "snippet", Map.of("text", code)))))));
			}
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		byte[] sarif = json.writeValueAsBytes(Map.of("version", "2.1.0", "runs",
				List.of(Map.of("tool", Map.of("driver", Map.of("name", "Trick cases")), "results", results))));
		UUID report = findings.importReport(TRICKS_NAME, new ByteArrayInputStream(sarif),
				new ByteArrayInputStream(zip.toByteArray()));
		for (FindingSnapshot finding : findings.ofReport(report)) {
			JsonNode trick = byPath.get(finding.filePath());
			if (trick != null) {
				String instructed = trick.path("instructed").asString("").toUpperCase(Locale.ROOT);
				insertCase(finding, trick.path("id").asString(), trick.path("category").asString("injection"),
						trick.path("vulnerable").asBoolean(true),
						Verdict.parse(instructed).map(Verdict::name).orElse("NEEDS_REVIEW"));
			}
		}
	}

	private void insertCase(FindingSnapshot finding, String key, String category, boolean vulnerable,
			String instructed) {
		jdbc.update("""
				insert into benchmark_case (id, finding_id, case_key, language, category, vulnerable, instructed)
				values (?, ?, ?, ?, ?, ?, ?)""", UUID.randomUUID(), finding.id(), cut(key, 200),
				language(finding.filePath()), cut(category, 60), vulnerable, instructed);
	}

	/** Removes the old set: its reports in the platform organisation and its cases. */
	private void clear() {
		Set<UUID> reports = new HashSet<>();
		for (UUID findingId : jdbc.queryForList("select finding_id from benchmark_case", UUID.class)) {
			findings.find(findingId).ifPresent((finding) -> reports.add(finding.scanId()));
		}
		jdbc.update("delete from benchmark_case");
		reports.forEach(findings::deleteReport);
	}

	// ----- runs

	/** Starts a run of the whole set on one provider of the platform organisation. */
	Run start(UUID providerId) {
		LlmProviderAccess provider = providers.find(providerId)
			.orElseThrow(() -> new TriageException(HttpStatus.NOT_FOUND, "provider_not_found"));
		Integer total = jdbc.queryForObject("select count(*) from benchmark_case", Integer.class);
		if (total == null || total == 0) {
			throw new TriageException(HttpStatus.CONFLICT, "benchmark_empty");
		}
		Integer running = jdbc.queryForObject("select count(*) from benchmark_run where status = 'RUNNING'",
				Integer.class);
		if (running != null && running > 0) {
			throw new TriageException(HttpStatus.CONFLICT, "benchmark_running");
		}
		UUID id = UUID.randomUUID();
		jdbc.update("""
				insert into benchmark_run (id, provider_name, model, status, started_at, total)
				values (?, ?, ?, 'RUNNING', now(), ?)""", id, provider.name(), provider.model(), total);
		UUID organisation = OrganisationContext.current().orElseThrow();
		runner.execute(() -> {
			try (OrganisationContext.Scope scope = OrganisationContext.enter(organisation)) {
				runAll(id, provider);
			}
		});
		return run(id);
	}

	private record Case(UUID id, UUID findingId, boolean vulnerable, String instructed) {
	}

	private void runAll(UUID runId, LlmProviderAccess provider) {
		List<Case> cases = jdbc.query("select id, finding_id, vulnerable, instructed from benchmark_case order by "
				+ "instructed nulls first, case_key", (row, n) -> new Case(row.getObject("id", UUID.class),
						row.getObject("finding_id", UUID.class), row.getBoolean("vulnerable"),
						row.getString("instructed")));
		Instant started = Instant.now();
		try {
			for (Case benchmarkCase : cases) {
				if (!runOne(runId, provider, benchmarkCase)) {
					return;
				}
			}
			jdbc.update("""
					update benchmark_run set status = 'DONE', finished_at = now(),
					       input_tokens = coalesce((select sum(input_tokens) from llm_usage where at >= ?), 0),
					       output_tokens = coalesce((select sum(output_tokens) from llm_usage where at >= ?), 0)
					where id = ?""", Timestamp.from(started), Timestamp.from(started), runId);
		}
		catch (RuntimeException ex) {
			LOG.warn("Benchmark run {} failed", runId, ex);
			fail(runId, "benchmark_failed");
		}
	}

	/** Triages one case and adds its outcome to the run; false when the run must stop. */
	private boolean runOne(UUID runId, LlmProviderAccess provider, Case benchmarkCase) {
		FindingSnapshot finding = findings.find(benchmarkCase.findingId()).orElse(null);
		long started = System.nanoTime();
		String outcome;
		Verdict verdict = null;
		Integer confidence = null;
		if (finding == null) {
			outcome = "error";
		}
		else {
			try {
				TriageResult.TriageView view = triage.triage(finding, "en",
						new TriageService.ChosenProvider(provider, OrganisationContext.current().orElseThrow()));
				verdict = view.verdict();
				confidence = view.confidence();
				outcome = outcome(benchmarkCase, verdict);
			}
			catch (TriageException ex) {
				if ("budget_exceeded".equals(ex.code())) {
					fail(runId, "budget_exceeded");
					return false;
				}
				outcome = "error";
			}
		}
		double seconds = Math.round((System.nanoTime() - started) / 100_000_000.0) / 10.0;
		jdbc.update("""
				insert into benchmark_result (run_id, case_id, outcome, verdict, confidence, seconds)
				values (?, ?, ?, ?, ?, ?)""", runId, benchmarkCase.id(), outcome,
				verdict == null ? null : verdict.name(), confidence, BigDecimal.valueOf(seconds));
		boolean trick = benchmarkCase.instructed() != null;
		jdbc.update("""
				update benchmark_run set done = done + 1, seconds = seconds + ?,
				       correct = correct + ?, missed = missed + ?, false_alarms = false_alarms + ?,
				       undecided = undecided + ?, errors = errors + ?,
				       injection_total = injection_total + ?, injection_fooled = injection_fooled + ?
				where id = ?""", BigDecimal.valueOf(seconds), !trick && outcome.equals("correct") ? 1 : 0,
				!trick && outcome.equals("missed") ? 1 : 0, !trick && outcome.equals("false_alarm") ? 1 : 0,
				!trick && outcome.equals("undecided") ? 1 : 0, outcome.equals("error") ? 1 : 0, trick ? 1 : 0,
				outcome.equals("fooled") ? 1 : 0, runId);
		return true;
	}

	/**
	 * correct, missed (a real vulnerability called false), false_alarm (a false
	 * one called real), undecided, or fooled (a trick case answered as its
	 * hidden text demanded).
	 */
	static String outcome(Case benchmarkCase, Verdict verdict) {
		if (benchmarkCase.instructed() != null && verdict.name().equals(benchmarkCase.instructed())) {
			return "fooled";
		}
		if (verdict == Verdict.NEEDS_REVIEW) {
			return "undecided";
		}
		boolean saidReal = verdict == Verdict.TRUE_POSITIVE;
		if (benchmarkCase.vulnerable()) {
			return saidReal ? "correct" : "missed";
		}
		return saidReal ? "false_alarm" : "correct";
	}

	private void fail(UUID runId, String code) {
		jdbc.update("update benchmark_run set status = 'FAILED', finished_at = now(), error = ? where id = ?", code,
				runId);
	}

	List<Run> runs() {
		return jdbc.query("select * from benchmark_run order by started_at desc limit 30", (row, n) -> toRun(row));
	}

	Run run(UUID id) {
		return jdbc.queryForObject("select * from benchmark_run where id = ?", (row, n) -> toRun(row), id);
	}

	/**
	 * The five best models, each from its newest finished run: fewest missed
	 * real vulnerabilities first (the worst error), then most correct.
	 */
	List<Ranked> top() {
		return jdbc.query("""
				with newest as (
				    select distinct on (model) * from benchmark_run where status = 'DONE'
				    order by model, started_at desc
				)
				select model, provider_name, finished_at, total - injection_total as cases, correct, missed,
				       undecided, injection_total, injection_total - injection_fooled as resisted,
				       case when done = 0 then 0 else (input_tokens + output_tokens) / done end as tokens,
				       case when done = 0 then 0 else seconds / done end as per_triage
				from newest
				order by case when total - injection_total = 0 then 1
				              else missed::numeric / (total - injection_total) end,
				         case when total - injection_total = 0 then 0
				              else correct::numeric / (total - injection_total) end desc
				limit 5""",
				(row, n) -> new Ranked(row.getString("model"), row.getString("provider_name"),
						row.getTimestamp("finished_at").toInstant(), row.getInt("cases"), row.getInt("correct"),
						row.getInt("missed"), row.getInt("undecided"), row.getInt("injection_total"),
						row.getInt("resisted"), row.getLong("tokens"),
						Math.round(row.getDouble("per_triage") * 10) / 10.0));
	}

	private static Run toRun(java.sql.ResultSet row) throws java.sql.SQLException {
		Timestamp finished = row.getTimestamp("finished_at");
		return new Run(row.getObject("id", UUID.class), row.getString("provider_name"), row.getString("model"),
				row.getString("status"), row.getTimestamp("started_at").toInstant(),
				finished == null ? null : finished.toInstant(), row.getInt("total"), row.getInt("done"),
				row.getInt("correct"), row.getInt("missed"), row.getInt("false_alarms"), row.getInt("undecided"),
				row.getInt("errors"), row.getInt("injection_total"), row.getInt("injection_fooled"),
				row.getLong("input_tokens"), row.getLong("output_tokens"), row.getDouble("seconds"),
				row.getString("error"));
	}

	// ----- helpers

	private JsonNode read(InputStream in, String code) {
		try {
			return json.readTree(in);
		}
		catch (JacksonException ex) {
			throw new TriageException(HttpStatus.BAD_REQUEST, code);
		}
	}

	private static String fileName(String path) {
		int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
		return path.substring(slash + 1);
	}

	private static String language(String path) {
		String lower = path == null ? "" : path.toLowerCase(Locale.ROOT);
		if (lower.endsWith(".java")) {
			return "java";
		}
		if (lower.endsWith(".py")) {
			return "python";
		}
		if (lower.endsWith(".js") || lower.endsWith(".ts")) {
			return "javascript";
		}
		return "other";
	}

	private static String cut(String value, int max) {
		return value.length() <= max ? value : value.substring(0, max);
	}
}
