package io.github.ncibioussama.triagewarden.triage;

import java.util.Locale;
import java.util.Optional;

public enum Verdict {

	/** The code is vulnerable in the way the rule describes. */
	TRUE_POSITIVE,

	/** The code is not vulnerable in that way. */
	FALSE_POSITIVE,

	/** What the model was shown is not enough to decide. */
	NEEDS_REVIEW;

	/** Reads the verdict of the agent runtime, which writes it in lowercase. */
	static Optional<Verdict> parse(String value) {
		if (value == null) {
			return Optional.empty();
		}
		try {
			return Optional.of(valueOf(value.trim().toUpperCase(Locale.ROOT)));
		}
		catch (IllegalArgumentException ex) {
			return Optional.empty();
		}
	}
}
