package io.github.ncibioussama.triagewarden.llmgateway;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import io.github.ncibioussama.triagewarden.organisation.OrganisationContext;
import io.github.ncibioussama.triagewarden.organisation.Organisations;
import io.github.ncibioussama.triagewarden.settings.LlmProviderAccess;

/**
 * The token meter (C1) and the monthly limit (C2) of the current
 * organisation. Every query runs under row-level security, so an
 * organisation only ever counts and sees its own tokens.
 *
 * The limit is checked before a call, with the most that call could cost
 * (its prompt and its largest answer). Two calls at the very same moment can
 * pass together, so a limit can be passed by one call at most.
 */
@Component
class TokenMeter {

	private final JdbcTemplate jdbc;

	private final Organisations organisations;

	TokenMeter(JdbcTemplate jdbc, Organisations organisations) {
		this.jdbc = jdbc;
		this.organisations = organisations;
	}

	/** Usage of the month, per day and model, with the limit. */
	record Report(long limit, long used, long remaining, List<Day> days) {
	}

	record Day(LocalDate day, String model, long inputTokens, long outputTokens, long calls, boolean estimated) {
	}

	/** @throws LlmException "budget_exceeded" when this call could pass the monthly limit */
	void requireBudget(long tokensAtMost) {
		if (used() + tokensAtMost > limit()) {
			throw new LlmException("budget_exceeded");
		}
	}

	/** Tokens left this month; zero or less means no call may start. */
	long remaining() {
		return limit() - used();
	}

	void record(LlmProviderAccess provider, Completion completion, UUID findingId) {
		// Row-level security fills in the organisation and checks it.
		jdbc.update("""
				insert into llm_usage (provider_name, model, input_tokens, output_tokens, estimated, finding_id)
				values (?, ?, ?, ?, ?, ?)""",
				provider.name(), provider.model(), completion.inputTokens(), completion.outputTokens(),
				completion.estimated(), findingId);
	}

	Report report() {
		List<Day> days = jdbc.query("""
				select (at at time zone 'utc')::date as day, model, sum(input_tokens) as input,
				       sum(output_tokens) as output, count(*) as calls, bool_or(estimated) as estimated
				from llm_usage
				where at >= date_trunc('month', now() at time zone 'utc') at time zone 'utc'
				group by 1, 2 order by 1 desc, 2""",
				(row, n) -> new Day(row.getObject("day", LocalDate.class), row.getString("model"),
						row.getLong("input"), row.getLong("output"), row.getLong("calls"),
						row.getBoolean("estimated")));
		long limit = limit();
		long used = days.stream().mapToLong((day) -> day.inputTokens() + day.outputTokens()).sum();
		return new Report(limit, used, limit - used, days);
	}

	private long used() {
		// The month is in UTC: the same for every organisation, wherever it is.
		Long used = jdbc.queryForObject("""
				select coalesce(sum(input_tokens + output_tokens), 0) from llm_usage
				where at >= date_trunc('month', now() at time zone 'utc') at time zone 'utc'""", Long.class);
		return used == null ? 0 : used;
	}

	private long limit() {
		UUID organisation = OrganisationContext.current()
			.orElseThrow(() -> new IllegalStateException("The token meter needs a current organisation"));
		return organisations.monthlyTokenLimit(organisation);
	}
}
