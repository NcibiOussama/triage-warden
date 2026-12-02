package io.github.ncibioussama.triagewarden.organisation;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The audit trail of the current organisation: who did what, when.
 * Append-only: the database refuses to change or delete a line.
 *
 * Record only what happened, never secrets: no API key, no prompt, no code.
 * A line is written in the transaction of the action when there is one, so
 * an action that rolls back leaves no line.
 */
@Component
public class AuditLog {

	/** The actor of the calls the agent runtime makes through the LLM gateway. */
	public static final String AGENT_RUNTIME = "agent-runtime";

	private static final int MAX_VALUE = 200;

	private static final int MAX_DETAILS = 2000;

	private static final int MAX_PAGE = 100;

	private final JdbcTemplate jdbc;

	private final JsonMapper json;

	AuditLog(JdbcTemplate jdbc, JsonMapper json) {
		this.jdbc = jdbc;
		this.json = json;
	}

	/** One line of the audit, as the owner reads it. */
	public record Entry(long id, Instant at, String actor, String action, String target, Map<String, Object> details,
			String ip) {
	}

	/** Records an action of the logged-in user, in the current organisation. */
	public void record(String action, String target, Map<String, ?> details) {
		record(SecurityContextHolder.getContext().getAuthentication(), action, target, details);
	}

	/** Records an action of this user (for login and logout, where the context changes). */
	public void record(Authentication actor, String action, String target, Map<String, ?> details) {
		String subject = null;
		String name = "unknown";
		if (actor != null && actor.getPrincipal() instanceof OidcUser user) {
			subject = user.getSubject();
			name = user.getEmail() != null ? user.getEmail() : user.getPreferredUsername();
		}
		insert(subject, name, action, target, details);
	}

	/** Records an action of the platform itself, such as the agent runtime's calls. */
	public void recordSystem(String actorName, String action, String target, Map<String, ?> details) {
		insert(null, actorName, action, target, details);
	}

	/** The newest lines first; "before" is the id of the last line the reader has. */
	public List<Entry> read(Long before, int limit) {
		int size = Math.clamp(limit, 1, MAX_PAGE);
		return jdbc.query("""
				select id, at, actor_name, action, target, details, ip from audit_event
				where (?::bigint is null or id < ?::bigint) order by id desc limit ?""",
				(row, n) -> new Entry(row.getLong("id"), row.getTimestamp("at").toInstant(), row.getString("actor_name"),
						row.getString("action"), row.getString("target"), parse(row.getString("details")),
						row.getString("ip")),
				before, before, size);
	}

	private void insert(String subject, String actorName, String action, String target, Map<String, ?> details) {
		String organisation = OrganisationContext.current()
			.orElseThrow(() -> new IllegalStateException("An audit line needs a current organisation"))
			.toString();
		// The connection may have been taken before the organisation was known
		// (creating an organisation, accepting an invitation): tell PostgreSQL now.
		jdbc.queryForObject("select set_config('app.organisation_id', ?, false)", String.class, organisation);
		// Row-level security fills in the organisation and checks it.
		jdbc.update("""
				insert into audit_event (actor_subject, actor_name, action, target, details, ip)
				values (?, ?, ?, ?, ?, ?)""",
				subject, cut(actorName), action, target == null ? null : cut(target), write(details), clientAddress());
	}

	private String write(Map<String, ?> details) {
		Map<String, Object> clean = new LinkedHashMap<>();
		if (details != null) {
			details.forEach((key, value) -> clean.put(key, value instanceof Number || value instanceof Boolean ? value
					: cut(String.valueOf(value))));
		}
		try {
			String text = json.writeValueAsString(clean);
			return text.length() <= MAX_DETAILS ? text : "{\"truncated\":true}";
		}
		catch (JacksonException ex) {
			return "{}";
		}
	}

	private Map<String, Object> parse(String text) {
		try {
			return json.readValue(text, new TypeReference<Map<String, Object>>() {
			});
		}
		catch (JacksonException ex) {
			return Map.of();
		}
	}

	private static String cut(String value) {
		return value.length() <= MAX_VALUE ? value : value.substring(0, MAX_VALUE);
	}

	/** The address of the browser (nginx passes it on); none outside a request. */
	private static String clientAddress() {
		if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes request) {
			return cut(request.getRequest().getRemoteAddr());
		}
		return null;
	}
}
