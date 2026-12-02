package io.github.ncibioussama.triagewarden.activity;

import java.util.Map;
import java.util.UUID;

/** How other modules write to the activity log of a report. */
public interface ActivityLog {

	enum Level {

		/** A step that went as expected. */
		INFO,

		/** The end of a job that worked. */
		SUCCESS,

		/** Something failed. */
		ERROR
	}

	/**
	 * Records one event. It never throws: a failure to log must not stop the
	 * work it describes.
	 *
	 * @param findingId the finding the event is about, or null for the report
	 * @param code a short stable name, translated by the console, such as
	 * "triage.verdict"
	 * @param params the values the message shows. Never put a secret here.
	 */
	void record(UUID scanId, UUID findingId, Level level, String code, Map<String, ?> params);
}
