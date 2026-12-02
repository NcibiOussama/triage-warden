package io.github.ncibioussama.triagewarden.activity;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Service
class JpaActivityLog implements ActivityLog {

	private static final Logger LOG = LoggerFactory.getLogger(JpaActivityLog.class);

	static final int MAX_VALUE_CHARS = 300;

	static final int MAX_EVENTS_PER_READ = 500;

	private static final int MAX_PARAMS_CHARS = 4000;

	private final ActivityEventRepository events;

	private final JsonMapper json;

	JpaActivityLog(ActivityEventRepository events, JsonMapper json) {
		this.events = events;
		this.json = json;
	}

	/**
	 * Joins the transaction of the caller when there is one: an import logs
	 * nothing if it fails. A triage has no transaction, so each of its events
	 * is saved at once and the console sees the progress live.
	 */
	@Override
	@Transactional
	public void record(UUID scanId, UUID findingId, Level level, String code, Map<String, ?> params) {
		try {
			Map<String, Object> clean = new LinkedHashMap<>();
			params.forEach((key, value) -> clean.put(key, cut(value)));
			String text = json.writeValueAsString(clean);
			if (text.length() > MAX_PARAMS_CHARS) {
				text = "{}";
			}
			events.save(new ActivityEvent(scanId, findingId, Instant.now(), level, code, text));
		}
		catch (RuntimeException ex) {
			LOG.warn("Could not record activity event {}: {}", code, ex.getClass().getSimpleName());
		}
	}

	@Transactional(readOnly = true)
	List<ActivityView> read(UUID scanId, long afterId) {
		return events.findByScanIdAndIdGreaterThanOrderByIdAsc(scanId, afterId, Limit.of(MAX_EVENTS_PER_READ))
			.stream()
			.map((event) -> new ActivityView(event.getId(), event.getFindingId(), event.getAt(), event.getLevel(),
					event.getCode(), params(event.getParams())))
			.toList();
	}

	private Map<String, Object> params(String text) {
		try {
			return json.readValue(text, new TypeReference<Map<String, Object>>() {
			});
		}
		catch (JacksonException ex) {
			return Map.of();
		}
	}

	/** Numbers and booleans stay as they are; anything else becomes short text. */
	private static Object cut(Object value) {
		if (value == null || value instanceof Number || value instanceof Boolean) {
			return value;
		}
		String text = value.toString();
		return text.length() <= MAX_VALUE_CHARS ? text : text.substring(0, MAX_VALUE_CHARS);
	}

	record ActivityView(long id, UUID findingId, Instant at, Level level, String code, Map<String, Object> params) {
	}
}
